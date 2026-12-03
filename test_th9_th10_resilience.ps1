# ==============================================================================
# TH9-TH10 AUTOMATED VERIFICATION & EVIDENCE COLLECTOR
# Runs ALL 7 Mandatory Scenarios (Section 8.2 of TH9-10.pdf) against Docker Compose:
#   SC1: Happy Path Multi-Service Workflow + DB Verification
#   SC2: Provider 404 Business Error -> 400 + CircuitBreaker Stays CLOSED
#   SC3A: Provider Down #1 (tournament-service x2) -> CircuitBreaker OPEN Fail-Fast + Fallback
#   SC3B: Provider Down #2 (ranking-service) -> Result Confirm Queues Sync (202) + Auto Recovery
#   SC4: Slow Provider (5000ms delay vs 3000ms readTimeout) -> Bounded 504 Timeout
#   SC5: Duplicate Request / Idempotency-Key (CREATED -> REPLAYED -> 409 Conflict)
#   SC6: Recovery Testing (Providers restarted -> Readiness UP -> CircuitBreaker CLOSED)
#   SC7: Correlation ID Cross-Service Log Trace + 20-Request Latency Benchmark + Actuator Probes
# ==============================================================================
$ErrorActionPreference = "Stop"

$EVIDENCE_DIR = Join-Path $PSScriptRoot "docs\evidence"
New-Item -ItemType Directory -Force -Path $EVIDENCE_DIR | Out-Null

$results = [System.Collections.Generic.List[object]]::new()
function Record-Test($id, $name, $passed, $detail) {
    $status = if ($passed) { "PASS" } else { "FAIL" }
    Write-Host ("[{0}] {1} - {2} | {3}" -f $status, $id, $name, $detail)
    $results.Add([pscustomobject]@{ id = $id; name = $name; status = $status; detail = $detail })
}

function Invoke-HttpRaw($method, $url, $headers = @{}, $body = $null) {
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    try {
        $params = @{ Method = $method; Uri = $url; Headers = $headers; UseBasicParsing = $true }
        if ($null -ne $body) {
            $params.ContentType = "application/json; charset=utf-8"
            $params.Body = [System.Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Depth 6 -Compress))
        }
        $resp = Invoke-WebRequest @params
        $sw.Stop()
        return [pscustomobject]@{
            statusCode = [int]$resp.StatusCode
            headers    = $resp.Headers
            body       = $resp.Content
            durationMs = $sw.ElapsedMilliseconds
        }
    } catch [System.Net.WebException] {
        $sw.Stop()
        $errResp = $_.Exception.Response
        if ($null -ne $errResp) {
            $sr = New-Object System.IO.StreamReader($errResp.GetResponseStream())
            $txt = $sr.ReadToEnd()
            return [pscustomobject]@{
                statusCode = [int]$errResp.StatusCode
                headers    = $errResp.Headers
                body       = $txt
                durationMs = $sw.ElapsedMilliseconds
            }
        }
        return [pscustomobject]@{ statusCode = 0; headers = @{}; body = $_.Exception.Message; durationMs = $sw.ElapsedMilliseconds }
    }
}

Write-Host "=== AUTHENTICATING AS ORGANIZER1, REFEREE1 & ADMIN ==="
$orgTk = (Invoke-RestMethod -Method Post "http://localhost:8080/api/v1/auth/login" -ContentType "application/json" -Body '{"username":"organizer1","password":"organizer123"}').accessToken
$refTk = (Invoke-RestMethod -Method Post "http://localhost:8080/api/v1/auth/login" -ContentType "application/json" -Body '{"username":"referee1","password":"referee123"}').accessToken
$admTk = (Invoke-RestMethod -Method Post "http://localhost:8080/api/v1/auth/login" -ContentType "application/json" -Body '{"username":"admin","password":"admin123"}').accessToken

$runTag = (Get-Date -Format "HHmmss")

# Pre-clean any leftover rows from prior interrupted runs
docker compose exec -T postgres-db psql -U sports -d result_db -c "DELETE FROM results WHERE match_id > 20;" | Out-Null
docker compose exec -T postgres-db psql -U sports -d notification_db -c "DELETE FROM notifications WHERE id > 15;" | Out-Null
docker compose exec -T postgres-db psql -U sports -d match_db -c "DELETE FROM idempotency_records WHERE idempotency_key LIKE 'th9-%'; DELETE FROM matches WHERE id > 20;" | Out-Null

# ------------------------------------------------------------------------------
# SCENARIO 7A: ACTUATOR LIVENESS, READINESS, INFO, METRICS & ENV-BLOCKED
# ------------------------------------------------------------------------------
$ports = @(8761, 8080, 8081, 8091, 8082, 8083, 8084, 8085, 8086, 8087, 8088)
$probeReport = @()
$allProbesOk = $true
foreach ($p in $ports) {
    $liv = Invoke-HttpRaw "GET" "http://localhost:$p/actuator/health/liveness"
    $rdy = Invoke-HttpRaw "GET" "http://localhost:$p/actuator/health/readiness"
    $inf = Invoke-HttpRaw "GET" "http://localhost:$p/actuator/info"
    $met = Invoke-HttpRaw "GET" "http://localhost:$p/actuator/metrics"
    $env = Invoke-HttpRaw "GET" "http://localhost:$p/actuator/env"
    $ok = ($liv.statusCode -eq 200) -and ($rdy.statusCode -eq 200) -and ($inf.statusCode -eq 200) -and ($met.statusCode -eq 200) -and ($env.statusCode -in @(401, 403, 404))
    if (-not $ok) { $allProbesOk = $false }
    $probeReport += [pscustomobject]@{
        port = $p; liveness = $liv.statusCode; readiness = $rdy.statusCode; info = $inf.statusCode; metrics = $met.statusCode; envBlocked = $env.statusCode
    }
}
$probeReport | ConvertTo-Json -Depth 4 | Set-Content (Join-Path $EVIDENCE_DIR "sc7-actuator-probes.json") -Encoding UTF8
Record-Test "SC7-PROBES" "Actuator Liveness/Readiness/Info/Metrics + Env Blocked (11 ports)" $allProbesOk "11/11 ports checked"

# ------------------------------------------------------------------------------
# SCENARIO 7B: CORRELATION ID TRACING ACROSS 3 SERVICES + 20-REQUEST BENCHMARK
# ------------------------------------------------------------------------------
$corrId = "th9-corr-$runTag"
$traceResp = Invoke-HttpRaw "GET" "http://localhost:8080/api/v1/matches/discovery/tournament-instance" @{ "X-Correlation-Id" = $corrId }
Start-Sleep -Seconds 1
$traceLogs = docker compose logs --since 2m api-gateway match-service tournament-service tournament-service-2 | Select-String $corrId
$traceLogs | Out-File (Join-Path $EVIDENCE_DIR "sc7-correlation-logs.txt") -Encoding UTF8
$hasGw = ($traceLogs | Out-String) -match "api-gateway"
$hasMatch = ($traceLogs | Out-String) -match "match-service"
$hasTour = ($traceLogs | Out-String) -match "tournament-service"
Record-Test "SC7-TRACE" "Correlation ID across 3 services (Gateway -> Match -> Tournament)" ($traceResp.statusCode -eq 200 -and $hasGw -and $hasMatch -and $hasTour) "corrId=$corrId gw=$hasGw match=$hasMatch tour=$hasTour"

$latencies = @()
$instanceHits = @{}
for ($i = 1; $i -le 20; $i++) {
    $r = Invoke-HttpRaw "GET" "http://localhost:8080/api/v1/matches/discovery/tournament-instance"
    $latencies += $r.durationMs
    if ($r.statusCode -eq 200) {
        $inst = ($r.body | ConvertFrom-Json).providerInstance.instanceId
        if (-not $instanceHits.ContainsKey($inst)) { $instanceHits[$inst] = 0 }
        $instanceHits[$inst]++
    }
}
$sortedLat = $latencies | Sort-Object
$avgLat = [math]::Round(($latencies | Measure-Object -Average).Average, 2)
$p95Lat = $sortedLat[[math]::Min($sortedLat.Count - 1, [int][math]::Floor($sortedLat.Count * 0.95))]
$perfObj = [pscustomobject]@{
    totalRequests = 20
    minMs = $sortedLat[0]
    avgMs = $avgLat
    p95Ms = $p95Lat
    maxMs = $sortedLat[-1]
    instanceDistribution = $instanceHits
    samplesMs = $latencies
}
$perfObj | ConvertTo-Json -Depth 4 | Set-Content (Join-Path $EVIDENCE_DIR "sc7-performance-20req.json") -Encoding UTF8
Record-Test "SC7-PERF" "20-Request Latency & LoadBalancer Distribution" ($sortedLat.Count -eq 20 -and $instanceHits.Keys.Count -eq 2) "min=$($sortedLat[0])ms avg=${avgLat}ms p95=${p95Lat}ms max=$($sortedLat[-1])ms"

# ------------------------------------------------------------------------------
# SCENARIO 1 & 5: HAPPY PATH + IDEMPOTENCY-KEY (CREATED -> REPLAYED -> 409)
# ------------------------------------------------------------------------------
$idemKey = "th9-ps-idem-$runTag"
$pastMatchTime = (Get-Date).AddDays(-1).ToString("yyyy-MM-ddT18:00:00")
$matchPayload = @{
    tournamentId = 1; competitionId = 1; round = "TH9 Idem $runTag"
    participant1Id = 1; participant2Id = 2; matchTime = $pastMatchTime
    location = "SVD TH9 $runTag"; refereeUsername = "referee1"; referee = "Trong Tai TH9"
}
$beforeCount = [int](docker compose exec -T postgres-db psql -U sports -d match_db -tAc "SELECT count(*) FROM matches;").Trim()
$m1 = Invoke-HttpRaw "POST" "http://localhost:8080/api/v1/matches" @{ Authorization = "Bearer $orgTk"; "Idempotency-Key" = $idemKey; "X-Correlation-Id" = "th9-sc1-$runTag" } $matchPayload
$m2 = Invoke-HttpRaw "POST" "http://localhost:8080/api/v1/matches" @{ Authorization = "Bearer $orgTk"; "Idempotency-Key" = $idemKey } $matchPayload
$diffPayload = $matchPayload.Clone(); $diffPayload.location = "SVD Khac $runTag"
$m3 = Invoke-HttpRaw "POST" "http://localhost:8080/api/v1/matches" @{ Authorization = "Bearer $orgTk"; "Idempotency-Key" = $idemKey } $diffPayload
$afterCount = [int](docker compose exec -T postgres-db psql -U sports -d match_db -tAc "SELECT count(*) FROM matches;").Trim()

$m1Id = if ($m1.statusCode -eq 201) { ($m1.body | ConvertFrom-Json).id } else { $null }
$m2Id = if ($m2.statusCode -eq 200) { ($m2.body | ConvertFrom-Json).id } else { $null }
$sc5Obj = [pscustomobject]@{
    idempotencyKey = $idemKey
    firstCall  = @{ status = $m1.statusCode; idemHeader = "$($m1.headers['X-Idempotency-Status'])"; matchId = $m1Id; ms = $m1.durationMs }
    secondCall = @{ status = $m2.statusCode; idemHeader = "$($m2.headers['X-Idempotency-Status'])"; matchId = $m2Id; ms = $m2.durationMs }
    thirdConflict = @{ status = $m3.statusCode; body = $m3.body }
    dbMatchesBefore = $beforeCount; dbMatchesAfter = $afterCount
}
$sc5Obj | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $EVIDENCE_DIR "sc1-sc5-idempotency.json") -Encoding UTF8
$idemOk = ($m1.statusCode -eq 201) -and ($m2.statusCode -eq 200) -and ($m1Id -eq $m2Id) -and ($m3.statusCode -eq 409) -and (($afterCount - $beforeCount) -eq 1)
Record-Test "SC1-SC5-IDEM" "Happy Path + Idempotency-Key (CREATED -> REPLAYED -> 409 Conflict)" $idemOk "m1Id=$m1Id m2Id=$m2Id m3=$($m3.statusCode) dbDelta=$($afterCount - $beforeCount)"

# ------------------------------------------------------------------------------
# SCENARIO 2: PROVIDER 404 BUSINESS ERROR (NO RETRY, CIRCUIT BREAKER STAYS CLOSED)
# ------------------------------------------------------------------------------
$badPayload = $matchPayload.Clone(); $badPayload.tournamentId = 999999
$err404 = Invoke-HttpRaw "POST" "http://localhost:8080/api/v1/matches" @{ Authorization = "Bearer $orgTk"; "X-Correlation-Id" = "th9-sc2-404-$runTag" } $badPayload
$cbAfter404 = Invoke-RestMethod "http://localhost:8080/api/v1/matches/resilience/status"
$sc2Obj = [pscustomobject]@{ status = $err404.statusCode; durationMs = $err404.durationMs; body = $err404.body; circuitBreakerAfter404 = $cbAfter404 }
$sc2Obj | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $EVIDENCE_DIR "sc2-provider-404.json") -Encoding UTF8
Record-Test "SC2-404" "Provider 404 -> Consumer 400 & CircuitBreaker stays CLOSED" ($err404.statusCode -eq 400 -and $cbAfter404.state -eq "CLOSED") "http=$($err404.statusCode) cb=$($cbAfter404.state) ms=$($err404.durationMs)"

# ------------------------------------------------------------------------------
# SCENARIO 4: SLOW PROVIDER TIMEOUT (5000ms delay vs 3000ms readTimeout -> 504)
# ------------------------------------------------------------------------------
$slowPayload = $matchPayload.Clone(); $slowPayload.location = "SVD Slow $runTag"; $slowPayload.matchTime = (Get-Date).AddDays(-2).ToString("yyyy-MM-ddT14:00:00")
$beforeSlowCount = [int](docker compose exec -T postgres-db psql -U sports -d match_db -tAc "SELECT count(*) FROM matches;").Trim()
$slowResp = Invoke-HttpRaw "POST" "http://localhost:8080/api/v1/matches" @{
    Authorization = "Bearer $orgTk"
    "X-Test-Delay-Ms" = "5000"
    "X-Correlation-Id" = "th9-sc4-slow-$runTag"
} $slowPayload
$afterSlowCount = [int](docker compose exec -T postgres-db psql -U sports -d match_db -tAc "SELECT count(*) FROM matches;").Trim()
$slowLogs = docker compose logs --since 1m match-service tournament-service tournament-service-2 | Select-String "th9-sc4-slow-$runTag|TIMEOUT|TEST_FAULT_INJECTION"
$slowLogs | Out-File (Join-Path $EVIDENCE_DIR "sc4-slow-timeout-logs.txt") -Encoding UTF8
$sc4Obj = [pscustomobject]@{
    injectedDelayMs = 5000
    configuredReadTimeoutMs = 3000
    status = $slowResp.statusCode
    elapsedMs = $slowResp.durationMs
    body = $slowResp.body
    dbMatchesBefore = $beforeSlowCount
    dbMatchesAfter = $afterSlowCount
}
$sc4Obj | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $EVIDENCE_DIR "sc4-slow-provider-timeout.json") -Encoding UTF8
$sc4Ok = ($slowResp.statusCode -eq 504) -and ($slowResp.durationMs -ge 2500) -and ($slowResp.durationMs -lt 4800) -and ($beforeSlowCount -eq $afterSlowCount)
Record-Test "SC4-SLOW" "Slow Provider (5000ms) aborted at ~3000ms timeout -> HTTP 504 & 0 dirty DB writes" $sc4Ok "http=$($slowResp.statusCode) elapsed=$($slowResp.durationMs)ms dbDelta=$($afterSlowCount - $beforeSlowCount)"

# ------------------------------------------------------------------------------
# SCENARIO 3B: SECOND PROVIDER FAILURE (STOP ranking-service -> 202 ACCEPTED + AUTO RECOVERY)
# ------------------------------------------------------------------------------
Write-Host "=== SC3B: Stopping ranking-service to test 2nd provider failure & ResultSyncRecoveryWorker ==="
$startM = Invoke-HttpRaw "PUT" "http://localhost:8080/api/v1/matches/$m1Id" @{ Authorization = "Bearer $orgTk" } @{
    tournamentId = 1; competitionId = 1; round = "TH9 Idem $runTag"; participant1Id = 1; participant2Id = 2
    matchTime = $pastMatchTime; location = "SVD TH9 $runTag"; refereeUsername = "referee1"; referee = "Trong Tai TH9"; status = "ONGOING"
}
$recRes = Invoke-HttpRaw "POST" "http://localhost:8080/api/v1/results" @{ Authorization = "Bearer $refTk" } @{
    matchId = $m1Id; scoreParticipant1 = 2; scoreParticipant2 = 1; notes = "TH9 SC3B test"
}
$resId = if ($recRes.statusCode -in @(200, 201)) { ($recRes.body | ConvertFrom-Json).result.id } else { $null }

docker compose stop ranking-service | Out-Null
Start-Sleep -Seconds 11
$confirmWhileRankDown = Invoke-HttpRaw "PUT" "http://localhost:8080/api/v1/results/$resId/confirm" @{
    Authorization = "Bearer $orgTk"; "X-Correlation-Id" = "th9-sc3b-rankdown-$runTag"
}
$resStateWhileDown = (docker compose exec -T postgres-db psql -U sports -d result_db -tAc "SELECT id, match_id, status, sync_status, match_synced, ranking_synced, sync_attempts FROM results WHERE id = $resId;").Trim()
docker compose start ranking-service | Out-Null

$rankRecovered = $false
for ($w = 0; $w -lt 25; $w++) {
    Start-Sleep -Seconds 2
    $rh = Invoke-HttpRaw "GET" "http://localhost:8088/actuator/health/readiness"
    if ($rh.statusCode -eq 200) { $rankRecovered = $true; break }
}
$autoSynced = $false
$resStateAfterRecovery = ""
for ($w = 0; $w -lt 22; $w++) {
    Start-Sleep -Seconds 2
    $resStateAfterRecovery = (docker compose exec -T postgres-db psql -U sports -d result_db -tAc "SELECT id, match_id, status, sync_status, match_synced, ranking_synced, sync_attempts FROM results WHERE id = $resId;").Trim()
    if ($resStateAfterRecovery -match "\|SYNCED\|t\|t\|") { $autoSynced = $true; break }
}
$sc3bLogs = docker compose logs --since 2m result-service | Select-String "th9-sc3b-rankdown-$runTag|ranking-service|Sync worker"
$sc3bLogs | Out-File (Join-Path $EVIDENCE_DIR "sc3b-ranking-logs.txt") -Encoding UTF8

$sc3bObj = [pscustomobject]@{
    matchId = $m1Id; resultId = $resId
    startMatchStatus = $startM.statusCode
    recordResultStatus = $recRes.statusCode
    confirmStatusWhileRankingDown = $confirmWhileRankDown.statusCode
    resultDbRowWhileDown = $resStateWhileDown
    rankingRecoveredReadiness = $rankRecovered
    autoSyncedAfterRecovery = $autoSynced
    resultDbRowAfterRecovery = $resStateAfterRecovery
}
$sc3bObj | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $EVIDENCE_DIR "sc3b-ranking-failure-recovery.json") -Encoding UTF8
$sc3bOk = ($confirmWhileRankDown.statusCode -eq 202) -and ($resStateWhileDown -match "\|CONFIRMED\|FAILED\|t\|f\|") -and $rankRecovered -and $autoSynced
Record-Test "SC3B-RANK" "2nd Provider Down (ranking-service) -> 202 Accepted (FAILED sync) + Auto-Recovered (SYNCED)" $sc3bOk "confirmHttp=$($confirmWhileRankDown.statusCode) downRow=[$resStateWhileDown] afterRow=[$resStateAfterRecovery]"

# ------------------------------------------------------------------------------
# SCENARIO 3A & SCENARIO 6: STOP TOURNAMENT-SERVICE x2 -> CIRCUIT BREAKER OPEN FAIL-FAST -> RECOVERY
# ------------------------------------------------------------------------------
Write-Host "=== SC3A: Stopping both tournament-service instances to trigger Resilience4j Circuit Breaker OPEN ==="
docker compose stop tournament-service tournament-service-2 | Out-Null
Start-Sleep -Seconds 12

$downCalls = @()
for ($i = 1; $i -le 6; $i++) {
    $r = Invoke-HttpRaw "GET" "http://localhost:8080/api/v1/matches/discovery/tournament-instance" @{ "X-Correlation-Id" = "th9-sc3a-call$i-$runTag" }
    $downCalls += [pscustomobject]@{ call = $i; status = $r.statusCode; durationMs = $r.durationMs; body = $r.body }
}
$cbOpenStatus = Invoke-RestMethod "http://localhost:8080/api/v1/matches/resilience/status"
$safeFallbackResp = Invoke-HttpRaw "GET" "http://localhost:8080/api/v1/matches/discovery/tournament-instance/safe"
$cbMetricCalls = Invoke-HttpRaw "GET" "http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.calls"
$cbMetricDecoded = $null
if ($cbMetricCalls.statusCode -eq 200) {
    $cbMetricDecoded = Invoke-RestMethod "http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.calls"
}
$sc3aLogs = docker compose logs --since 1m match-service api-gateway | Select-String "CIRCUIT_BREAKER|th9-sc3a"
$sc3aLogs | Out-File (Join-Path $EVIDENCE_DIR "sc3a-circuit-breaker-logs.txt") -Encoding UTF8

$sc3aObj = [pscustomobject]@{
    callsWhileDown = $downCalls
    resilienceStatusWhenOpen = $cbOpenStatus
    safeFallbackResponse = ($safeFallbackResp.body | ConvertFrom-Json)
    actuatorCircuitBreakerMetric = $cbMetricDecoded
}
$sc3aObj | ConvertTo-Json -Depth 6 | Set-Content (Join-Path $EVIDENCE_DIR "sc3a-circuit-breaker-open.json") -Encoding UTF8
$fastFailMs = $downCalls[-1].durationMs
$sc3aOk = ($cbOpenStatus.state -eq "OPEN") -and ($cbOpenStatus.numberOfNotPermittedCalls -ge 1) -and ($fastFailMs -lt 150) -and ($safeFallbackResp.statusCode -eq 200) -and (($safeFallbackResp.body | ConvertFrom-Json).fallbackUsed -eq $true) -and ($cbMetricCalls.statusCode -eq 200)
Record-Test "SC3A-CB" "Tournament x2 Down -> CircuitBreaker OPEN True Fail-Fast (<150ms) + Degraded Fallback" $sc3aOk "cbState=$($cbOpenStatus.state) notPermitted=$($cbOpenStatus.numberOfNotPermittedCalls) failFastMs=${fastFailMs}ms fallback=$($safeFallbackResp.statusCode) metricHttp=$($cbMetricCalls.statusCode)"

Write-Host "=== SC6: Restarting tournament-service x2 & Waiting for Readiness + CircuitBreaker Recovery (CLOSED) ==="
docker compose start tournament-service tournament-service-2 | Out-Null
$tourUp = $false
for ($w = 0; $w -lt 30; $w++) {
    Start-Sleep -Seconds 2
    $r1 = Invoke-HttpRaw "GET" "http://localhost:8081/actuator/health/readiness"
    $r2 = Invoke-HttpRaw "GET" "http://localhost:8091/actuator/health/readiness"
    if ($r1.statusCode -eq 200 -and $r2.statusCode -eq 200) { $tourUp = $true; break }
}
# Wait until waitDurationInOpenState (15s) expires + Eureka cache refreshes, then send recovery probes
Start-Sleep -Seconds 18
$recCalls = @()
for ($i = 1; $i -le 4; $i++) {
    $rc = Invoke-HttpRaw "GET" "http://localhost:8080/api/v1/matches/discovery/tournament-instance" @{ "X-Correlation-Id" = "th9-sc6-rec$i-$runTag" }
    $recCalls += [pscustomobject]@{ call = $i; status = $rc.statusCode; durationMs = $rc.durationMs }
    Start-Sleep -Milliseconds 300
}
$cbRecoveredStatus = Invoke-RestMethod "http://localhost:8080/api/v1/matches/resilience/status"
$sc6Obj = [pscustomobject]@{
    readinessBothUp = $tourUp
    recoveryCalls = $recCalls
    resilienceStatusAfterRecovery = $cbRecoveredStatus
}
$sc6Obj | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $EVIDENCE_DIR "sc6-recovery.json") -Encoding UTF8
$sc6Ok = $tourUp -and ($cbRecoveredStatus.state -eq "CLOSED") -and ($recCalls[-1].status -eq 200)
Record-Test "SC6-REC" "Providers Restarted -> Readiness UP & CircuitBreaker Auto-Recovered to CLOSED" $sc6Ok "tourUp=$tourUp cbState=$($cbRecoveredStatus.state) lastHttp=$($recCalls[-1].status)"

# ------------------------------------------------------------------------------
# CLEANUP TEMPORARY TEST RECORDS (KEEP CLEAN SAMPLE DATA: 5/20/15/15)
# ------------------------------------------------------------------------------
Write-Host "=== CLEANING UP TEMPORARY TH9-TH10 TEST DATA ==="
docker compose exec -T postgres-db psql -U sports -d result_db -c "DELETE FROM results WHERE match_id > 20;" | Out-Null
docker compose exec -T postgres-db psql -U sports -d notification_db -c "DELETE FROM notifications WHERE id > 15;" | Out-Null
docker compose exec -T postgres-db psql -U sports -d match_db -c "DELETE FROM idempotency_records WHERE idempotency_key LIKE 'th9-%'; DELETE FROM matches WHERE id > 20;" | Out-Null
Invoke-RestMethod -Method Post "http://localhost:8080/api/v1/rankings/competition/1/recalculate" -Headers @{ Authorization = "Bearer $admTk" } | Out-Null

$summary = [pscustomobject]@{
    executedAt = (Get-Date).ToString("o")
    totalScenarios = $results.Count
    passed = ($results | Where-Object { $_.status -eq "PASS" }).Count
    failed = ($results | Where-Object { $_.status -eq "FAIL" }).Count
    results = $results
}
$summary | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $EVIDENCE_DIR "summary.json") -Encoding UTF8
Write-Host "`n=== TH9-TH10 SUMMARY: $($summary.passed) / $($summary.totalScenarios) PASS (FAIL=$($summary.failed)) ==="
if ($summary.failed -gt 0) { exit 1 }
