# BÁO CÁO BÀI THỰC HÀNH 9–10: KIỂM THỬ, GIÁM SÁT DỊCH VỤ VÀ QUẢN LÝ GIAO TIẾP GIỮA CÁC DỊCH VỤ

- **Học phần:** Phát triển phần mềm hướng dịch vụ (PTPMHDV 2026)
- **Đề tài Bài tập lớn:** Xây dựng và phát triển hệ thống quản lý thi đấu thể thao theo kiến trúc hướng dịch vụ (**VN Sports SOA**)
- **Nhóm thực hiện:** Nhóm 12 — **Vũ Trung Nghĩa** (MSSV: `2024603532`)
- **Nền tảng kỹ thuật:** 10 Microservices Spring Boot 4.1.1 (Java 17), Netflix Eureka + Spring Cloud LoadBalancer, Database-per-Service (8 PostgreSQL DB), RabbitMQ, Resilience4j 2.3.0, Spring Boot Actuator + Micrometer, Docker Compose (13 container).
- **Thời điểm thực thi kiểm chứng:** `28/11/2026` trên cụm Docker Compose thực tế (`sports-management-system`).

---

## 1. Nhiệm vụ 1: Thiết kế kiểm thử dịch vụ (Service Testing Plan)

### 1.1. Danh mục dịch vụ và quan hệ Consumer – Provider

| STT | Service | Service ID (Eureka) | Cổng | CSDL / Hạ tầng | Vai trò giao tiếp chính |
| :-: |---|---| :-: |---|---|
| 1 | `service-registry` | `SERVICE-REGISTRY` | `8761` | — | Control Plane đăng ký & khám phá địa chỉ dịch vụ |
| 2 | `api-gateway` | `API-GATEWAY` | `8080` | Stateless | Data Plane định tuyến tới 8 dịch vụ nghiệp vụ, truyền `X-Correlation-Id` |
| 3 | `auth-service` | `AUTH-SERVICE` | `8083` | `auth_db` | Cấp JWT HMAC-SHA256 và kiểm soát 5 vai trò RBAC |
| 4 | `tournament-service` (x2) | `TOURNAMENT-SERVICE` | `8081`, `8091` | `tournament_db` | **Provider #1** (2 instance Round-Robin) quản lý giải đấu, môn, nội dung, thể thức |
| 5 | `match-service` | `MATCH-SERVICE` | `8082` | `match_db`, RabbitMQ | **Consumer chính** của `tournament-service`, `team-service`, `athlete-service`, `result-service`; gắn **Resilience4j Circuit Breaker**, **Idempotency-Key** và phát sự kiện `MATCH_FINISHED` |
| 6 | `team-service` | `TEAM-SERVICE` | `8085` | `team_db` | Provider đội tuyển & đội hình; gọi `athlete-service`, `match-service` |
| 7 | `athlete-service` | `ATHLETE-SERVICE` | `8086` | `athlete_db` | Provider hồ sơ VĐV & kiểm soát PII |
| 8 | `result-service` | `RESULT-SERVICE` | `8087` | `result_db` | **Consumer thứ 2** của `match-service`, `tournament-service`, `ranking-service`; có `ResultSyncRecoveryWorker` tự phục hồi đồng bộ khi `ranking-service` gián đoạn |
| 9 | `ranking-service` | `RANKING-SERVICE` | `8088` | `ranking_db` | **Provider #2** tính toán lại bảng xếp hạng theo nội dung thi đấu |
| 10 | `notification-service` | `NOTIFICATION-SERVICE` | `8084` | `notification_db`, RabbitMQ | Consumer bất đồng bộ nhận sự kiện `MATCH_FINISHED`, chống trùng theo `matchId` |

### 1.2. Sơ đồ kiến trúc giao tiếp & luồng nghiệp vụ liên dịch vụ

```mermaid
flowchart LR
    Client["Client / Newman / Script"] -->|"X-Correlation-Id, JWT, Idempotency-Key"| GW["API Gateway :8080\nJdkClientHttpRequestFactory\nNo blind 503 retry"]
    GW -->|"lb://match-service"| MS["Match Service :8082\nIdempotencyService +\nResilience4j CircuitBreaker"]
    MS -->|"Timeout 3s / CB CLOSED"| TS1["Tournament Service :8081"]
    MS -->|"Round-Robin 50/50"| TS2["Tournament Service :8091"]
    GW -->|"lb://result-service"| RS["Result Service :8087\nResultSyncRecoveryWorker"]
    RS -->|"Mark FINISHED"| MS
    RS -->|"Recalculate Standings"| RK["Ranking Service :8088"]
    MS -.->|"RabbitMQ MATCH_FINISHED"| NS["Notification Service :8084"]
```

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (Organizer/Referee)
    participant G as API Gateway (:8080)
    participant M as Match Service (:8082)
    participant T as Tournament Service (:8081/:8091)
    participant R as Result Service (:8087)
    participant K as Ranking Service (:8088)

    Note over C,T: Luồng 1: Tạo trận đấu với Idempotency-Key & Circuit Breaker
    C->>G: POST /api/v1/matches (X-Correlation-Id, Idempotency-Key)
    G->>M: Forward request + X-Correlation-Id
    M->>M: Kiểm tra Idempotency-Key (SHA-256 payload hash)
    M->>T: GET /api/v1/tournaments/{id} (Timeout 3s, Resilience4j CB)
    alt Tournament hợp lệ (200 OK)
        T-->>M: 200 OK + X-Instance-Id
        M-->>G: 201 Created (X-Idempotency-Status: CREATED)
    else Tournament không tồn tại (404)
        T-->>M: 404 (CB ignoreExceptions -> vẫn CLOSED)
        M-->>G: 400 Bad Request (không retry)
    else Provider chậm > 3000ms
        M-->>G: 504 Gateway Timeout (hủy sớm, không retry, 0 ghi rác DB)
    else Provider sập -> CB OPEN
        M-->>G: 503 Service Unavailable (Fail-fast ~2ms, không gọi mạng)
    end

    Note over C,K: Luồng 2: Xác nhận kết quả & Tự phục hồi khi Ranking Service gián đoạn
    C->>G: PUT /api/v1/results/{id}/confirm
    G->>R: Forward + X-Correlation-Id
    R->>M: Cập nhật trạng thái trận -> FINISHED
    R->>K: POST /api/v1/rankings/competition/{id}/recalculate
    alt Ranking Service đang DOWN
        R->>R: Lưu CONFIRMED + syncStatus=FAILED, nextSyncAt=+15s
        R-->>G: 202 Accepted (không mất kết quả)
        Note over R,K: Khi Ranking Service bật lại -> ResultSyncRecoveryWorker tự đồng bộ -> SYNCED
    end
```

### 1.3. Chiến lược kiểm thử 4 tầng & Tiêu chí chấp nhận

| Tầng kiểm thử | Công cụ / Bộ test | Phạm vi | Tiêu chí đạt (Pass Criteria) |
|---|---|---|---|
| **1. Unit & MockMvc** | JUnit 5 + Mockito + MockMvc (`.\mvnw.cmd test`) | Toàn bộ 10 module (gồm `Th9Th10ResilienceAndIdempotencyTest`, `Th9Th10FaultInjectionTest`) | 100% test PASS (`0` error/failure), chứng minh CB, Timeout `504`, Idempotency & mặc định tắt Fault Injection (`404`) |
| **2. API / Business / Negative / Monitoring** | Postman / Newman (`postman/th9-th10-testing-resilience.json`) | **27 requests / 50 assertions** qua Gateway & Actuator | 27/27 request PASS, 50/50 assertion PASS, không lộ stack trace |
| **3. Live Chaos, Failure & Recovery** | PowerShell Orchestrator (`test_th9_th10_resilience.ps1`) | Đủ **7 nhóm kịch bản bắt buộc Mục 8.2** (9 kịch bản chi tiết, dừng/bật thật **2 Provider khác nhau**) | 9/9 kịch bản PASS, DB sau dọn giữ nguyên `5` giải, `20` trận, `15` kết quả, `15` thông báo |
| **4. Regression Testing** | Toàn bộ test cũ TH1–TH8 (10 module Maven) | Xác minh thay đổi TH9–TH10 không phá vỡ luồng cũ | `127/127` JUnit tests PASS |

### 1.4. Phân loại Test Cases đã xây dựng (36 kịch bản API/Live + 6 JUnit TH9–TH10)

| Nhóm kiểm thử | Yêu cầu tối thiểu (Mục 8.1) | Số lượng đã thực hiện | Danh sách mã Test Case |
|---| :-: | :-: |---|
| **API Testing** | 5 | **6** | `TC-API-01`..`TC-API-06` (Login JWT, Tournaments paged/detail, Matches, Gateway Routes) |
| **Business Testing** | 5 | **7** | `TC-BUS-01`..`05`, `TC-IDEM-01`..`02`, `SC1-SC5-IDEM` (Create, Idempotency `CREATED/REPLAYED/409`, Trùng lịch `409`, Chặn ép `FINISHED 403`, Dashboard) |
| **Integration Testing** | 5 | **6** | `TC-INT-01`..`03`, `SC7-TRACE`, `SC7-PERF`, `SC1-SC5-IDEM` (Discovery, CB Telemetry, Safe Read, Correlation ID 3 service, Round-Robin 20 req) |
| **Negative Testing** | 3 | **6** | `TC-NEG-01`..`05`, `SC2-404`, `TC-MON-05` (Provider `404->400` giữ CB `CLOSED`, Validation `400`, No-JWT `401`, Chặn `/actuator/env`) |
| **Failure Testing** | 2 | **3** | `SC4-SLOW` (Timeout `504`), `SC3A-CB` (`tournament-service` x2 sập -> CB `OPEN` + Fallback), `SC3B-RANK` (`ranking-service` sập -> `202 Accepted`) |
| **Recovery Testing** | 1 | **2** | `SC6-REC` (bật lại `tournament-service` x2 -> Readiness `UP` + CB `CLOSED`), `SC3B-RANK` (bật lại `ranking-service` -> Worker tự đồng bộ `SYNCED`) |
| **Monitoring & Automated JUnit** | — | **12** | `TC-MON-01`..`06`, `SC7-PROBES` (11 cổng), 6 JUnit 5 mới TH9–TH10 trên tổng `127` test Maven |

---

## 2. Nhiệm vụ 2: Thực thi kiểm thử, Mẫu Test Case chuẩn 14 trường (Mục 8.3) & Báo cáo kết quả

### 2.1. Đặc tả Test Case tiêu biểu theo đúng Mẫu chuẩn 14 trường (Mục 8.3)

#### 1) `TC-SC1-SC5-IDEM` — Happy Path tạo trận đấu liên dịch vụ & chống gửi trùng `Idempotency-Key`

| Trường | Nội dung |
|---|---|
| **Test Case ID** | `TC-SC1-SC5-IDEM` |
| **Test Case Name** | Happy Path tạo trận đấu qua API Gateway kèm chống gửi lặp `Idempotency-Key` (`CREATED` → `REPLAYED` → `409 Conflict`) |
| **Test Type** | Integration / Business / Idempotency |
| **Objective** | Chứng minh luồng tạo trận liên dịch vụ (`Gateway -> Match -> Tournament`) hoạt động đúng và ngăn tạo trùng bản ghi khi client retry cùng `Idempotency-Key` |
| **Preconditions** | Cụm 13 container `healthy`; đăng nhập `organizer1` lấy JWT hợp lệ; bảng `match_db.matches` đang có `20` bản ghi |
| **Input Data** | `POST /api/v1/matches`, `Idempotency-Key: th9-ps-idem-193343`, `X-Correlation-Id: th9-sc1-193343`, payload hợp lệ (`tournamentId=1, competitionId=1, participant1Id=1, participant2Id=2`) |
| **Steps** | 1. Đếm `matches` trước khi gọi. 2. Gửi `POST` lần 1 với khóa trên. 3. Gửi lặp `POST` lần 2 y hệt khóa & payload. 4. Gửi `POST` lần 3 cùng khóa nhưng đổi `location`. 5. Đếm lại `matches` trong DB |
| **Expected Result** | Lần 1: `201 Created` (`X-Idempotency-Status: CREATED`); Lần 2: `200 OK` (`REPLAYED`, trả cùng `matchId`); Lần 3: `409 Conflict`; `dbDelta = +1` |
| **Actual Result** | Lần 1: `201` (`id=40`, `CREATED`, `150ms`); Lần 2: `200` (`id=40`, `REPLAYED`, `43ms`); Lần 3: `409 Conflict`; `dbMatchesBefore=20`, `dbMatchesAfter=21` (`dbDelta=1`) |
| **HTTP Status** | `201 Created` / `200 OK` / `409 Conflict` |
| **Execution Status** | **Pass** |
| **Evidence** | `../evidence/th9-th10/sc1-sc5-idempotency.json` |
| **Analysis** | Không phát sinh lỗi; băm SHA-256 payload chuẩn hóa phân biệt chính xác giữa retry hợp lệ (replay) và dùng nhầm khóa cho dữ liệu khác (`409`) |
| **Improvement** | Đã triển khai bảng `idempotency_records` + `IdempotencyService`; có thể bổ sung cơ chế TTL dọn khóa quá hạn (>24h) ở môi trường production |

#### 2) `TC-SC2-404` — Lỗi nghiệp vụ từ Provider (`404 Not Found`) không làm mở Circuit Breaker

| Trường | Nội dung |
|---|---|
| **Test Case ID** | `TC-SC2-404` |
| **Test Case Name** | Provider trả `404` cho giải đấu không tồn tại → Consumer ánh xạ `400` và giữ Circuit Breaker `CLOSED` |
| **Test Type** | Negative / Integration / Error Mapping |
| **Objective** | Xác minh lỗi dữ liệu đầu vào (`404`) được chuyển đổi thành thông báo nghiệp vụ rõ ràng, không retry và không bị tính nhầm là lỗi hạ tầng để mở Circuit Breaker |
| **Preconditions** | Giải đấu `id=999999` không tồn tại trong `tournament_db`; Circuit Breaker `tournamentService` đang ở trạng thái `CLOSED` |
| **Input Data** | `POST /api/v1/matches` với `tournamentId=999999`, `X-Correlation-Id: th9-sc2-404-193343` |
| **Steps** | 1. Gửi `POST /api/v1/matches` với `tournamentId=999999`. 2. Kiểm tra mã HTTP, thời gian phản hồi và body không lộ stack trace. 3. Gọi `GET /api/v1/matches/resilience/status` kiểm tra CB |
| **Expected Result** | Consumer trả `400 Bad Request` rõ nghĩa, không retry, không ghi DB, Circuit Breaker giữ `CLOSED` (`numberOfFailedCalls = 0`) |
| **Actual Result** | HTTP `400` trong `34ms`; `state=CLOSED`, `failureRate=0.0`, `numberOfBufferedCalls=6`, `numberOfFailedCalls=0`, `lastHandledInstance=tournament-service:8091` |
| **HTTP Status** | `400 Bad Request` |
| **Execution Status** | **Pass** |
| **Evidence** | `../evidence/th9-th10/sc2-provider-404.json` |
| **Analysis** | Cấu hình `ignoreExceptions(TournamentNotFoundException.class, ResourceNotFoundException.class)` trong Resilience4j tách bạch hoàn toàn lỗi nghiệp vụ `4xx` khỏi lỗi hạ tầng `5xx` |
| **Improvement** | Duy trì quy tắc phân tách `4xx` vs `5xx` đồng nhất trên mọi client liên dịch vụ |

#### 3) `TC-SC4-SLOW` — Slow Provider (`5000ms` delay vượt ngưỡng `3000ms` Timeout)

| Trường | Nội dung |
|---|---|
| **Test Case ID** | `TC-SC4-SLOW` |
| **Test Case Name** | Provider phản hồi chậm `5000ms` bị Consumer cắt đúng ngưỡng Timeout `3000ms` → trả `504 Gateway Timeout` |
| **Test Type** | Failure / Slow Provider / Timeout |
| **Objective** | Chứng minh Consumer không chờ vô hạn, không retry trên timeout và không ghi dữ liệu rác khi Provider bị chậm |
| **Preconditions** | Cụm chạy test với `APP_TEST_FAULT_INJECTION_ENABLED=true`, `SERVICES_READ_TIMEOUT_MS=3000`; `matches` đang có `21` dòng |
| **Input Data** | `POST /api/v1/matches` kèm header `X-Test-Delay-Ms: 5000`, `X-Correlation-Id: th9-sc4-slow-193343` |
| **Steps** | 1. Đếm `matches` trước test. 2. Gửi `POST` có delay `5000ms`. 3. Đo thời gian phản hồi và HTTP status. 4. Đếm lại `matches` và trích log 2 service theo Correlation ID |
| **Expected Result** | Ngắt quanh mốc `3000ms` (`< 4800ms`), trả `504 Gateway Timeout`, `dbDelta = 0`, log ghi rõ `[TIMEOUT]` và `[SLOW_REQUEST]` |
| **Actual Result** | Trả `504` sau **`3016ms`** (`match-service` ghi `durationMs=3007`), `dbMatchesBefore=21`, `dbMatchesAfter=21` (`dbDelta=0`) |
| **HTTP Status** | `504 Gateway Timeout` |
| **Execution Status** | **Pass** |
| **Evidence** | `../evidence/th9-th10/sc4-slow-provider-timeout.json`, `../evidence/th9-th10/sc4-slow-timeout-logs.txt` |
| **Analysis** | Trước TH9, vòng lặp retry trên `RuntimeException` có thể làm nhân đôi thời gian treo thành `6s` và trả `503` mơ hồ; sau khi thêm `isTimeoutCause()`, yêu cầu dừng đúng 1 lần ở `3016ms` |
| **Improvement** | Đã triển khai phân loại `504 Gateway Timeout` không retry và khóa mặc định tắt fault-injection (`false` → trả `404`) ở production |

#### 4) `TC-SC3A-CB` — Provider #1 (`tournament-service` x2) sập → Circuit Breaker `OPEN` Fail-Fast + Fallback

| Trường | Nội dung |
|---|---|
| **Test Case ID** | `TC-SC3A-CB` |
| **Test Case Name** | Dừng cả 2 instance `tournament-service` → kích hoạt Resilience4j Circuit Breaker `OPEN` fail-fast (`<150ms`) & Degraded Fallback |
| **Test Type** | Failure / Resilience / Circuit Breaker |
| **Objective** | Kiểm chứng khả năng bảo vệ Consumer bằng Circuit Breaker fail-fast khi toàn bộ Provider #1 không khả dụng và cung cấp phản hồi suy giảm an toàn cho luồng đọc |
| **Preconditions** | Cả 2 instance `tournament-service` (`:8081`, `:8091`) đang `UP`, Circuit Breaker ở trạng thái `CLOSED` |
| **Input Data** | 6 request `GET /api/v1/matches/discovery/tournament-instance` (`th9-sc3a-call1..6-193343`), tiếp theo là `/resilience/status`, `/discovery/tournament-instance/safe`, `/actuator/metrics/resilience4j.circuitbreaker.calls` |
| **Steps** | 1. Dừng 2 container `tournament-service` và `tournament-service-2`. 2. Đợi 12s để Eureka/LoadBalancer cập nhật. 3. Gửi 6 request liên tiếp. 4. Kiểm tra `/resilience/status`, `/safe` và Micrometer metric |
| **Expected Result** | CB chuyển `OPEN` khi tỷ lệ lỗi ≥ `50%`; các call sau bị từ chối fail-fast `<150ms` (`503`); `/safe` trả `200 DEGRADED_FALLBACK`; Actuator metric trả `200` |
| **Actual Result** | CB chuyển `OPEN` tại call #2 (`failureRate=50.0%`, `notPermitted=4`); call #3–#6 fail-fast chỉ **`12ms–15ms`** (`2ms` nội bộ `match-service`); `/safe` trả `200 DEGRADED_FALLBACK`; metric HTTP `200` |
| **HTTP Status** | `503 Service Unavailable` (fail-fast `15ms`) / `200 OK` (fallback) |
| **Execution Status** | **Pass** |
| **Evidence** | `../evidence/th9-th10/sc3a-circuit-breaker-open.json`, `../evidence/th9-th10/sc3a-circuit-breaker-logs.txt` |
| **Analysis** | Ở lần chạy thử đầu tiên, dù `match-service` fail-fast `3ms` nhưng Gateway bị trễ `1019ms` do Apache HttpClient 5 tự sleep `1s` + retry `503` (Retry Storm) |
| **Improvement** | Đã chuyển `ApiGatewayApplication` sang `JdkClientHttpRequestFactory` không auto-retry `503`, giảm độ trễ fail-fast từ **`1019ms` xuống `15ms`** (**giảm 98.5%**) |

#### 5) `TC-SC3B-RANK` — Provider #2 (`ranking-service`) sập khi xác nhận kết quả & Tự động phục hồi

| Trường | Nội dung |
|---|---|
| **Test Case ID** | `TC-SC3B-RANK` |
| **Test Case Name** | Dừng `ranking-service` khi xác nhận kết quả → trả `202 Accepted`, lưu an toàn và tự phục hồi `SYNCED` khi khởi động lại |
| **Test Type** | Failure / Recovery (Provider #2) |
| **Objective** | Chứng minh tính chịu lỗi & nhất quán dữ liệu cuối cùng trên nhà cung cấp thứ 2 hoàn toàn độc lập (`ranking-service`) |
| **Preconditions** | Trận `matchId=40` đang `ONGOING`, trọng tài `referee1` đã ghi nhận kết quả `resultId=38` (`2–1`) |
| **Input Data** | `PUT /api/v1/results/38/confirm` (`organizer1`, `X-Correlation-Id: th9-sc3b-rankdown-193343`) |
| **Steps** | 1. `docker compose stop ranking-service`. 2. Gọi confirm kết quả #38. 3. Truy vấn DB `result_db.results`. 4. `docker compose start ranking-service`. 5. Chờ Readiness `200` và chu kỳ `ResultSyncRecoveryWorker` kiểm tra lại DB |
| **Expected Result** | Khi dừng: trả `202 Accepted`, DB lưu `status=CONFIRMED, syncStatus=FAILED, matchSynced=true, rankingSynced=false, attempts=1`; khi bật lại: worker tự đồng bộ thành `syncStatus=SYNCED, rankingSynced=true, attempts=2` |
| **Actual Result** | HTTP `202 Accepted` (`817ms`); DB lúc dừng: `id=38, match=40, CONFIRMED, sync=FAILED, matchSynced=true, rankingSynced=false, attempts=1`; `rankingRecoveredReadiness=true`; DB sau phục hồi: `id=38, match=40, CONFIRMED, sync=SYNCED, matchSynced=true, rankingSynced=true, attempts=2` |
| **HTTP Status** | `202 Accepted` |
| **Execution Status** | **Pass** |
| **Evidence** | `../evidence/th9-th10/sc3b-ranking-failure-recovery.json`, `../evidence/th9-th10/sc3b-ranking-logs.txt` |
| **Analysis** | Ban tổ chức không bị mất thao tác xác nhận kết quả dù dịch vụ BXH gián đoạn; worker chạy nền (`@Scheduled` 15s) hoàn tất đồng bộ không cần can thiệp thủ công |
| **Improvement** | Kết hợp theo dõi metric hàng đợi `failedSyncResults` qua `/api/v1/results/statistics` để cảnh báo sớm khi vượt quá `MAX_AUTO_SYNC_ATTEMPTS=5` |

#### 6) `TC-SC6-REC` — Phục hồi Provider #1 & tự đóng Circuit Breaker (`OPEN` → `HALF_OPEN` → `CLOSED`)

| Trường | Nội dung |
|---|---|
| **Test Case ID** | `TC-SC6-REC` |
| **Test Case Name** | Khởi động lại `tournament-service` x2 → Readiness `UP` và Circuit Breaker tự chuyển `OPEN` → `CLOSED` |
| **Test Type** | Recovery |
| **Objective** | Chứng minh hệ thống tự phục hồi hoàn toàn (Self-healing) mà không cần khởi động lại Consumer hay Gateway |
| **Preconditions** | Sau `TC-SC3A-CB`: cả 2 instance `tournament-service` đang tắt, Circuit Breaker ở trạng thái `OPEN` (`waitDurationInOpenState=15s`) |
| **Input Data** | 4 request thăm dò `GET /api/v1/matches/discovery/tournament-instance` (`th9-sc6-rec1..4-193343`) |
| **Steps** | 1. `docker compose start tournament-service tournament-service-2`. 2. Kiểm tra `/actuator/health/readiness` cả 2 cổng `8081` & `8091`. 3. Chờ hết `15s` cửa sổ OPEN. 4. Gửi 4 request phục hồi và kiểm tra `/resilience/status` |
| **Expected Result** | Cả 2 cổng đạt Readiness `200 UP`, 4 call trả `200 OK`, CB tự đóng về `CLOSED` (`numberOfFailedCalls=0`) |
| **Actual Result** | `readinessBothUp=true`; 4 call trả `200 OK` (`48ms, 83ms, 30ms, 30ms`); `state=CLOSED`, `numberOfSuccessfulCalls=2`, `numberOfFailedCalls=0`, `numberOfNotPermittedCalls=0` |
| **HTTP Status** | `200 OK` |
| **Execution Status** | **Pass** |
| **Evidence** | `../evidence/th9-th10/sc6-recovery.json` |
| **Analysis** | Vòng đời `CLOSED -> OPEN -> HALF_OPEN -> CLOSED` vận hành chính xác, kết hợp Eureka heartbeat/refresh giúp khôi phục tự động hoàn toàn |
| **Improvement** | Giữ `eureka.client.registry-fetch-interval-seconds=3` và `loadbalancer.cache.ttl=3s` để rút ngắn thời gian hội tụ khi scale hoặc restart instance |

---

### 2.2. Báo cáo tổng hợp kết quả thực thi (Test Execution Report)

#### A. Tổng hợp 3 bộ kiểm thử tự động

| Bộ kiểm thử | Tổng số | Đạt (PASS) | Thất bại (FAIL) | Thời gian chạy | Bằng chứng |
|---| :-: | :-: | :-: | :-: |---|
| **JUnit 5 + MockMvc (10 module Maven)** | **127 tests** | **127** | **0** | ~3m 25s | `.\mvnw.cmd test` (`MVN_ALL_EXIT=0`) |
| **Postman / Newman Collection TH9–TH10** | **27 req / 50 assert** | **27 / 50** | **0 / 0** | `3s` (`avg 51ms`) | `../evidence/th9-th10/newman-th9-th10.json` |
| **Live Chaos, Monitoring & Resilience Suite** | **9 kịch bản** (đủ 7 mục 8.2) | **9** | **0** | ~1m 46s | `../evidence/th9-th10/summary.json` |

#### B. Chi tiết kết quả thực thi 9 kịch bản Live Verification (`test_th9_th10_resilience.ps1`)

| Test Case ID | Expected | Actual | Status | Evidence |
|---|---|---| :-: |---|
| `SC7-PROBES` | 11/11 cổng trả `200` cho `liveness`/`readiness`/`info`/`metrics` và chặn `/env` | 11/11 cổng trả `200`; `/env` bị chặn `401`/`403`/`404` | **PASS** | `../evidence/th9-th10/sc7-actuator-probes.json` |
| `SC7-TRACE` | Cùng 1 `X-Correlation-Id` xuất hiện trên log 3 service (`Gateway->Match->Tournament`) | `th9-corr-193343` ghi nhận đủ cả 3 container (`36ms / 10ms / 2ms`) | **PASS** | `../evidence/th9-th10/sc7-correlation-logs.txt` |
| `SC7-PERF` | 20/20 request thành công, phân tải cả 2 instance `tournament-service` | `20/20` HTTP `200`, `min=29ms`, `avg=32.05ms`, `p95=37ms`, chia **10/10** | **PASS** | `../evidence/th9-th10/sc7-performance-20req.json` |
| `SC1-SC5-IDEM` | `201 CREATED` → `200 REPLAYED` (cùng ID) → `409 Conflict`, `dbDelta=1` | `m1Id=40`, `m2Id=40`, `m3=409`, `dbMatches: 20 -> 21` (`dbDelta=1`) | **PASS** | `../evidence/th9-th10/sc1-sc5-idempotency.json` |
| `SC2-404` | Provider `404` → Consumer `400`, CB giữ `CLOSED` (`failedCalls=0`) | `http=400` (`34ms`), `cb=CLOSED`, `failedCalls=0` | **PASS** | `../evidence/th9-th10/sc2-provider-404.json` |
| `SC4-SLOW` | Slow Provider `5000ms` bị cắt quanh `3000ms` → `504`, `dbDelta=0` | `http=504`, `elapsed=3016ms`, `dbDelta=0` (không retry) | **PASS** | `../evidence/th9-th10/sc4-slow-provider-timeout.json` |
| `SC3B-RANK` | Dừng `ranking-service` → `202`, lưu `FAILED`; bật lại → tự đồng bộ `SYNCED` | `confirmHttp=202`, `CONFIRMED/FAILED (t/f, attempt=1)` → `CONFIRMED/SYNCED (t/t, attempt=2)` | **PASS** | `../evidence/th9-th10/sc3b-ranking-failure-recovery.json` |
| `SC3A-CB` | Dừng `tournament-service` x2 → CB `OPEN` fail-fast `<150ms` + `/safe=200` | `cbState=OPEN`, `notPermitted=4`, `failFastMs=15ms`, `/safe=200 DEGRADED_FALLBACK` | **PASS** | `../evidence/th9-th10/sc3a-circuit-breaker-open.json` |
| `SC6-REC` | Bật lại `tournament-service` x2 → Readiness `UP` & CB tự hồi `CLOSED` | `readinessBothUp=true`, `cbState=CLOSED`, `lastHttp=200` (`30ms`) | **PASS** | `../evidence/th9-th10/sc6-recovery.json` |

---

## 3. Nhiệm vụ 3: Giám sát dịch vụ (Service Monitoring & Observability)

### 3.1. Phân tách Liveness vs Readiness Probes, Info, Metrics và Bảo mật Actuator

Toàn bộ 10 microservice đã cấu hình Actuator chuẩn vận hành, **tách biệt thực chất Liveness và Readiness** (không cấu hình giống nhau máy móc):

- **Endpoints được phép truy cập:** `health,info,metrics,prometheus` với `show-details=never`.
- **`/actuator/health/liveness`:** chỉ kiểm tra `livenessState` (JVM còn sống, tránh restart nhầm khi DB/Broker gián đoạn ngắn).
- **`/actuator/health/readiness`:** kiểm tra sẵn sàng tiếp nhận lưu lượng theo phụ thuộc thật từng service:
  - `match-service`, `notification-service`: `readinessState,db,rabbit`.
  - `auth-service`, `tournament-service`, `team-service`, `athlete-service`, `result-service`, `ranking-service`: `readinessState,db`.
  - `api-gateway`, `service-registry`: `readinessState`.
- **Bảo mật endpoint nhạy cảm:** `/actuator/env`, `/actuator/beans`, `/actuator/heapdump` không expose và bị chặn (`401`/`403`/`404`) trên **11/11 cổng**.

| Cổng | Service | `/health/liveness` | `/health/readiness` | `/info` | `/metrics` | `/env` (Chặn) |
| :-: |---| :-: | :-: | :-: | :-: | :-: |
| `8761` | `service-registry` | `200` | `200` | `200` | `200` | `404` |
| `8080` | `api-gateway` | `200` | `200` | `200` | `200` | `404` |
| `8081` | `tournament-service` (#1) | `200` | `200` | `200` | `200` | `401` |
| `8091` | `tournament-service-2` (#2) | `200` | `200` | `200` | `200` | `401` |
| `8082` | `match-service` | `200` | `200` | `200` | `200` | `401` |
| `8083` | `auth-service` | `200` | `200` | `200` | `200` | `403` |
| `8084` | `notification-service` | `200` | `200` | `200` | `200` | `401` |
| `8085` | `team-service` | `200` | `200` | `200` | `200` | `401` |
| `8086` | `athlete-service` | `200` | `200` | `200` | `200` | `401` |
| `8087` | `result-service` | `200` | `200` | `200` | `200` | `401` |
| `8088` | `ranking-service` | `200` | `200` | `200` | `200` | `401` |

### 3.2. Truy vết Correlation ID xuyên 3 dịch vụ & Đo hiệu năng 20 Request

Trích nguyên văn log thật của mã **`th9-corr-193343`** đi xuyên suốt 3 container (`../evidence/th9-th10/sc7-correlation-logs.txt`):
```text
tournament-service-1 | 19:33:45.976 INFO [tournament-service] [th9-corr-193343] RequestIdFilter          : [API_TRACE] method=GET uri=/api/v1/instance-info status=200 durationMs=2
match-service-1      | 19:33:45.979 INFO [match-service]      [th9-corr-193343] RequestIdFilter          : [API_TRACE] method=GET uri=/api/v1/matches/discovery/tournament-instance status=200 durationMs=10
api-gateway-1        | 19:33:45.980 INFO [api-gateway]        [th9-corr-193343] GatewayRoutingController : Gateway routed GET /api/v1/matches/discovery/tournament-instance -> match-service status=200 durationMs=36
```

**Đo độ trễ 20 request liên tiếp & Phân tải Round-Robin** (`../evidence/th9-th10/sc7-performance-20req.json`):
- **Tỷ lệ thành công:** `20/20` (`100%` HTTP `200 OK`)
- **Độ trễ:** `min = 29ms` · `avg = 32.05ms` · `p95 = 37ms` · `max = 37ms` (không có outlier/spike)
- **Phân bổ LoadBalancer:** `tournament-service:8081` = **10 request** · `tournament-service:8091` = **10 request** (**50% / 50%**)

### 3.3. Phân tích 3 kịch bản log lỗi thực tế

1. **Slow Provider Timeout (`504`)** (`../evidence/th9-th10/sc4-slow-timeout-logs.txt`):
   ```text
   tournament-service-2-1 | [th9-sc4-slow-193343] TournamentController   : [TEST_FAULT_INJECTION] [tournament-service:8091] Delaying /api/v1/tournaments/1 by 5000ms
   match-service-1        | [th9-sc4-slow-193343] TournamentClient       : [TIMEOUT] Provider http://tournament-service timed out loading tournamentId=1 (no retry on slow timeout): Request cancelled
   match-service-1        | [th9-sc4-slow-193343] GlobalExceptionHandler : HTTP 504 returned: Tournament Service (TOURNAMENT-SERVICE) timed out while loading tournamentId=1
   match-service-1        | [th9-sc4-slow-193343] RequestIdFilter        : [SLOW_REQUEST] method=POST uri=/api/v1/matches status=504 durationMs=3007
   ```
2. **Circuit Breaker OPEN Fail-Fast (`503`)** (`../evidence/th9-th10/sc3a-circuit-breaker-logs.txt`):
   ```text
   match-service-1 | [th9-sc3a-call2-193343] ResilienceConfig       : [CIRCUIT_BREAKER] tournamentService state transition: State transition from CLOSED to OPEN
   match-service-1 | [th9-sc3a-call3-193343] ResilienceConfig       : [CIRCUIT_BREAKER_OPEN] tournamentService rejected call (fail-fast)
   match-service-1 | [th9-sc3a-call3-193343] RequestIdFilter        : [API_TRACE] method=GET uri=/api/v1/matches/discovery/tournament-instance status=503 durationMs=2
   api-gateway-1   | [th9-sc3a-call3-193343] GatewayRoutingController : Gateway routed GET /api/v1/matches/discovery/tournament-instance -> match-service status=503 durationMs=6
   ```
3. **Ranking Service Down (`202 Accepted` + Async Recovery)** (`../evidence/th9-th10/sc3b-ranking-logs.txt`):
   ```text
   result-service-1 | [th9-sc3b-rankdown-193343] RoundRobinLoadBalancer : No servers available for service: ranking-service
   result-service-1 | [th9-sc3b-rankdown-193343] RequestIdFilter        : [API_TRACE] method=PUT uri=/api/v1/results/38/confirm status=202 durationMs=817
   ```

---

## 4. Nhiệm vụ 4: Quản lý giao tiếp giữa các dịch vụ (Communication Management)

### 4.1. Bảng phân tích vấn đề & chính sách giao tiếp liên dịch vụ

| Cơ chế | Cấu hình áp dụng | Thành phần | Lý do kỹ thuật & Kiểm soát rủi ro |
|---|---|---|---|
| **Timeout** | `connect=2000ms`, `read=3000ms` (Consumer) / `10000ms` (Gateway) | `RestClientConfig`, `ApiGatewayApplication` | Ngăn Provider treo làm cạn thread pool Consumer; Gateway timeout > Consumer timeout để chuyển nguyên vẹn `504` |
| **Retry có kiểm soát** | Tối đa 1 retry cho lỗi kết nối tức thời trên `GET`; **KHÔNG retry** trên `404` và `Timeout`; tắt auto-retry `503` ở Gateway | `TournamentClient`, `ApiGatewayApplication` | Tận dụng failover giữa 2 instance `tournament-service`, nhưng ngăn hoàn toàn **Retry Storm** và tránh nhân đôi thời gian treo |
| **Circuit Breaker** | Resilience4j `tournamentService`: `slidingWindowSize=6`, `minimumNumberOfCalls=4`, `failureRateThreshold=50%`, `waitDurationInOpenState=15s`, `permittedCallsInHalfOpen=2`, `ignoreExceptions={404}` | `ResilienceConfig`, `TournamentClient` | Ngắt mạch tức thì khi lỗi hạ tầng ≥ 50%, không tính lỗi nghiệp vụ `404` là lỗi sập, tự mở thử lại sau `15s`, đo đạc qua Micrometer |
| **Fallback vs Fail-Fast** | **Degraded Fallback** (`200 DEGRADED_FALLBACK`) cho `/discovery/tournament-instance/safe`; **Fail-Fast** (`503`/`504`) cho `POST /api/v1/matches` | `MatchController`, `TournamentClient` | Thao tác đọc không chí mạng có thể trả cache instance cuối; **thao tác ghi trận đấu tuyệt đối không được tạo dữ liệu ảo** khi chưa xác thực được giải đấu |
| **Idempotency-Key** | Header `Idempotency-Key` + bảng `idempotency_records` + hash `SHA-256` payload chuẩn hóa (`201 CREATED` / `200 REPLAYED` / `409 Conflict`) | `IdempotencyService`, `MatchController` | Bảo vệ thao tác `POST` có tác dụng phụ tạo dữ liệu; **không áp dụng cho `GET`/`PUT`/`DELETE`** vốn đã có tính lũy đẳng tự nhiên |
| **Correlation ID** | `X-Correlation-Id` / `X-Request-Id` trên Header + SLF4J MDC | 10/10 microservices | Truy vết đầu-cuối một request duy nhất xuyên qua toàn bộ log đa dịch vụ |
| **Data Consistency** | DB commit cục bộ trước + `ResultSyncRecoveryWorker` (`@Scheduled` 15s, backoff tăng dần, tối đa 5 lần) + RabbitMQ chống trùng theo `matchId` | `result-service`, `notification-service` | Bảo đảm nhất quán dữ liệu cuối cùng (Eventual Consistency) không cần khóa phân tán 2PC |
| **Fault Injection an toàn** | `app.test.fault-injection.enabled=false` mặc định | `TournamentController`, `InstanceInfoController` | Môi trường production luôn trả `404` cho `/test/slow` và bỏ qua `X-Test-Delay-Ms` (xác minh bằng `Th9Th10FaultInjectionTest`) |

### 4.2. Vòng đời Resilience4j Circuit Breaker (`tournamentService`)

```mermaid
flowchart LR
    CLOSED["CLOSED<br/>Bình thường<br/>(bỏ qua lỗi 404)"] -->|"FailureRate >= 50%<br/>(tối thiểu 4/6 calls)"| OPEN["OPEN<br/>Fail-fast ~2ms<br/>(HTTP 503)"]
    OPEN -->|"Hết 15s<br/>(waitDurationInOpenState)"| HALF["HALF_OPEN<br/>Thử 2 probe calls"]
    HALF -->|"2/2 calls 200 OK"| CLOSED
    HALF -->|"Probe thất bại"| OPEN
```

---

## 5. Nhiệm vụ 5: Kiểm thử sự cố & phục hồi trên 2 Provider khác nhau

### 5.1. Provider #1 — `tournament-service` (2 instance `:8081` & `:8091`)

| Giai đoạn | Thao tác thực nghiệm | Kết quả quan sát thực tế |
|---|---|---|
| **Trước sự cố** | 20 request liên tiếp qua Gateway → Match → Tournament x2 | `20/20` HTTP `200`, `avg=32.05ms`, chia tải `10/10`, CB `CLOSED` |
| **Trong sự cố** | Dừng đồng thời cả `tournament-service` và `tournament-service-2` | Call #2 đưa tỷ lệ lỗi đạt `50%` → **CB chuyển `OPEN`**; Call #3–#6 **fail-fast trong `12ms–15ms`** (`2ms` nội bộ Match); `/safe` trả **`200 DEGRADED_FALLBACK`** kèm `cachedLastInstance=tournament-service:8081`; `match-service` vẫn `UP` |
| **Sau phục hồi** | Khởi động lại cả 2 instance, chờ Readiness `UP` + hết `15s` | Cả `:8081` & `:8091` đạt `readiness=200`; 4 call phục hồi trả `200 OK` (`30ms–83ms`); **CB tự hồi `OPEN -> HALF_OPEN -> CLOSED`** (`failedCalls=0`) |

### 5.2. Provider #2 — `ranking-service` (`:8088`)

| Giai đoạn | Thao tác thực nghiệm | Kết quả quan sát thực tế |
|---|---|---|
| **Trước sự cố** | Tạo trận `matchId=40`, chuyển `ONGOING`, trọng tài ghi kết quả `resultId=38` (`2–1`) | `startMatch=200`, `recordResult=201` |
| **Trong sự cố** | Dừng `ranking-service` → `organizer1` gọi `PUT /api/v1/results/38/confirm` | Trả **`202 Accepted`** (`817ms`); bảng `result_db.results` lưu an toàn `id=38, match=40, CONFIRMED, sync=FAILED, matchSynced=true, rankingSynced=false, attempts=1` |
| **Sau phục hồi** | Khởi động lại `ranking-service` → chờ Readiness `200` + chu kỳ `ResultSyncRecoveryWorker` | `rankingRecoveredReadiness=true`; worker tự động retry lần 2 thành công và cập nhật DB thành **`id=38, match=40, CONFIRMED, sync=SYNCED, matchSynced=true, rankingSynced=true, attempts=2`** |

### 5.3. Xác minh tính toàn vẹn dữ liệu trước và sau toàn bộ chuỗi sự cố

Sau khi chạy xong toàn bộ 9 kịch bản lỗi/chậm/phục hồi và dọn dữ liệu kiểm thử tạm, CSDL PostgreSQL giữ nguyên chính xác tập dữ liệu mẫu chuẩn, không phát sinh bản ghi mồ côi hay sai lệch:
`tournaments = 5` · `matches = 20` (`idempotency_th9 = 0`) · `results = 15` · `notifications = 15`.

---

## 6. Nhiệm vụ 6: Đề xuất và thực hiện cải thiện (Before TH8 vs After TH9–TH10)

Từ quá trình kiểm thử và phân tích log thực tế, nhóm đã thực hiện trực tiếp **4 cải thiện mã nguồn & kiến trúc** có đo đạc định lượng Before/After:

1. **Tích hợp Resilience4j Circuit Breaker & Degraded Fallback (`ResilienceConfig.java`, `TournamentClient.java`, `MatchController.java`):** Ngắt mạch tự động khi Provider #1 lỗi ≥ 50% (từ chối tức thì `2ms` nội bộ), bỏ qua lỗi nghiệp vụ `404`, bổ sung `/discovery/tournament-instance/safe` trả `200 DEGRADED_FALLBACK` và expose metric Resilience4j ra Actuator.
2. **Loại bỏ lỗi Retry Storm ngầm của Apache HttpClient 5 tại API Gateway (`ApiGatewayApplication.java`):** Qua log `o.a.h.c.h.i.c.HttpRequestRetryExec`, phát hiện Gateway mặc định tự động sleep `1000ms` và retry mọi phản hồi `503` — làm vô hiệu hóa fail-fast (`1019ms` & gấp đôi lưu lượng lỗi). Chuyển sang `JdkClientHttpRequestFactory` với timeout tường minh, **giảm độ trễ fail-fast từ `1019ms` xuống còn `15ms` (giảm `98.5%`)** và triệt tiêu 100% retry thừa.
3. **Chống tạo trùng trận đấu bằng `Idempotency-Key` + SHA-256 Hash (`IdempotencyRecord.java`, `IdempotencyService.java`, `MatchController.java`):** Ngăn double-submit/retry tạo trùng (`CREATED 201` → `REPLAYED 200`, `dbDelta=1`) và chặn tái sử dụng nhầm khóa cho payload khác (`409 Conflict`).
4. **Chuẩn hóa Timeout `504` (không retry) + Phân tách Liveness/Readiness Probes + Correlation ID 10 dịch vụ (`RequestIdFilter.java`, `RestClientConfig.java`, `SecurityConfig.java`, `application.properties`):** Cắt chuẩn Slow Provider `5000ms` tại **`3016ms` → `HTTP 504` (`0` bản ghi rác)**, tách probe Liveness/Readiness + chặn `/actuator/env` trên 11/11 cổng, truy vết `X-Correlation-Id` kèm `[SLOW_REQUEST]` xuyên suốt 3 container.

| Tiêu chí so sánh | Trước cải thiện (TH8) | Sau cải thiện (TH9–TH10) | Hiệu quả cải thiện |
|---|---|---|---|
| Độ trễ fail-fast khi Provider #1 sập (qua Gateway) | `~1019 ms` (auto-retry `503`, gấp đôi lưu lượng) | **`15 ms`** (`6ms` Gateway, `2ms` Match, `0` retry thừa) | **Giảm 98.5% độ trễ**, hết Retry Storm |
| Xử lý Slow Provider (`5000ms`) | Treo lâu hoặc retry nhân đôi, trả `503` chung chung | Cắt chuẩn **`3016 ms` → `504 Gateway Timeout`**, `0` ghi rác | Bảo vệ thread pool & phân biệt rõ timeout |
| Lỗi nghiệp vụ `404` từ Provider | Chưa tách biệt khỏi lỗi hạ tầng | Consumer trả `400` (`34ms`), CB giữ nguyên **`CLOSED`** | Không mở mạch nhầm vì lỗi người dùng |
| Khả năng đọc khi Provider sập | Toàn bộ trả `503` | `/safe` trả **`200 DEGRADED_FALLBACK`**; luồng ghi vẫn chặn chặt | Vừa duy trì UX đọc vừa bảo toàn dữ liệu ghi |
| Chống gửi trùng `POST /api/v1/matches` | Chưa có `Idempotency-Key` | **`201 CREATED` → `200 REPLAYED` → `409 Conflict`** | Chống tạo trùng tuyệt đối (`dbDelta=1`) |
| Giám sát Probes & Observability | Chỉ có `/actuator/health` chung | Tách `liveness`/`readiness` trên **11/11 cổng**, chặn `/env`, truy vết `X-Correlation-Id` + Micrometer CB | Chẩn đoán sự cố liên dịch vụ trong vài giây |
