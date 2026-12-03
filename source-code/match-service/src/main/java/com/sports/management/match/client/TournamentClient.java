package com.sports.management.match.client;

import com.sports.management.exception.ResourceNotFoundException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Component
public class TournamentClient {

    private static final Logger log = LoggerFactory.getLogger(TournamentClient.class);
    public static final String TEST_DELAY_HEADER = "X-Test-Delay-Ms";

    private final RestClient tournamentRestClient;
    private final RestClient teamRestClient;
    private final RestClient athleteRestClient;
    private final RestClient resultRestClient;
    private final String tournamentServiceUrl;
    private final CircuitBreaker tournamentCircuitBreaker;
    private volatile String lastHandledInstance = "N/A";

    @Autowired
    public TournamentClient(
            @LoadBalanced RestClient.Builder loadBalancedRestClientBuilder,
            @Value("${services.tournament.url:http://tournament-service}") String tournamentServiceUrl,
            @Value("${services.team.url:http://team-service}") String teamServiceUrl,
            @Value("${services.athlete.url:http://athlete-service}") String athleteServiceUrl,
            @Value("${services.result.url:http://result-service}") String resultServiceUrl,
            @Autowired(required = false) @Qualifier("tournamentService") CircuitBreaker tournamentCircuitBreaker) {

        this.tournamentServiceUrl = tournamentServiceUrl;
        this.tournamentRestClient = loadBalancedRestClientBuilder.clone()
                .baseUrl(tournamentServiceUrl)
                .build();
        this.teamRestClient = loadBalancedRestClientBuilder.clone()
                .baseUrl(teamServiceUrl)
                .build();
        this.athleteRestClient = loadBalancedRestClientBuilder.clone()
                .baseUrl(athleteServiceUrl)
                .build();
        this.resultRestClient = loadBalancedRestClientBuilder.clone()
                .baseUrl(resultServiceUrl)
                .build();
        this.tournamentCircuitBreaker = tournamentCircuitBreaker != null
                ? tournamentCircuitBreaker
                : createDefaultCircuitBreaker();
    }

    public TournamentClient(
            @LoadBalanced RestClient.Builder loadBalancedRestClientBuilder,
            String tournamentServiceUrl,
            String teamServiceUrl,
            String athleteServiceUrl,
            String resultServiceUrl) {
        this(loadBalancedRestClientBuilder, tournamentServiceUrl, teamServiceUrl, athleteServiceUrl, resultServiceUrl, null);
    }

    public TournamentClient(
            @LoadBalanced RestClient.Builder loadBalancedRestClientBuilder,
            String tournamentServiceUrl,
            String teamServiceUrl,
            String athleteServiceUrl) {
        this(loadBalancedRestClientBuilder, tournamentServiceUrl, teamServiceUrl, athleteServiceUrl, "http://result-service", null);
    }

    private static CircuitBreaker createDefaultCircuitBreaker() {
        CircuitBreakerConfig cfg = CircuitBreakerConfig.custom()
                .slidingWindowSize(6)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .ignoreExceptions(TournamentNotFoundException.class, ResourceNotFoundException.class)
                .build();
        return CircuitBreaker.of("tournamentService", cfg);
    }

    public boolean tournamentExists(Long tournamentId) {
        if (tournamentId == null) {
            return false;
        }
        try {
            return executeWithCircuitBreaker(() -> {
                RuntimeException lastFailure = null;
                for (int attempt = 1; attempt <= 2; attempt++) {
                    try {
                        var requestSpec = tournamentRestClient.get()
                                .uri("/api/v1/tournaments/{id}", tournamentId);
                        applyIncomingContextHeaders(requestSpec);

                        ResponseEntity<Void> response = requestSpec.retrieve()
                                .onStatus(
                                        status -> status.value() == 404,
                                        (req, res) -> {
                                            throw new TournamentNotFoundException();
                                        }
                                )
                                .toBodilessEntity();

                        String instanceId = response.getHeaders().getFirst("X-Instance-Id");
                        if (instanceId != null && !instanceId.isBlank()) {
                            this.lastHandledInstance = instanceId;
                            log.debug("Service discovery {} -> /api/v1/tournaments/{} handled by {}",
                                    tournamentServiceUrl, tournamentId, instanceId);
                        }
                        return true;
                    } catch (TournamentNotFoundException ex) {
                        throw ex;
                    } catch (RuntimeException ex) {
                        lastFailure = ex;
                        if (isTimeoutCause(ex)) {
                            log.warn("[TIMEOUT] Provider {} timed out verifying tournamentId={} (no retry on slow timeout): {}",
                                    tournamentServiceUrl, tournamentId, ex.getMessage());
                            throw ex;
                        }
                    }
                }
                throw lastFailure != null ? lastFailure : new IllegalStateException("Unknown provider error");
            });
        } catch (TournamentNotFoundException ex) {
            return false;
        } catch (CallNotPermittedException ex) {
            throw circuitOpenException("verifying tournamentId=" + tournamentId, ex);
        } catch (Exception ex) {
            throw mapProviderFailure("verifying tournamentId=" + tournamentId, ex);
        }
    }

    public Map<String, Object> getTournamentById(Long tournamentId) {
        if (tournamentId == null) {
            return null;
        }
        try {
            return executeWithCircuitBreaker(() -> {
                RuntimeException lastFailure = null;
                for (int attempt = 1; attempt <= 2; attempt++) {
                    try {
                        var requestSpec = tournamentRestClient.get()
                                .uri("/api/v1/tournaments/{id}", tournamentId);
                        applyIncomingContextHeaders(requestSpec);
                        ResponseEntity<Map<String, Object>> response = requestSpec.retrieve()
                                .onStatus(status -> status.value() == 404, (req, res) -> {
                                    throw new TournamentNotFoundException();
                                })
                                .toEntity(new ParameterizedTypeReference<Map<String, Object>>() {});
                        String instanceId = response.getHeaders().getFirst("X-Instance-Id");
                        if (instanceId != null && !instanceId.isBlank()) {
                            this.lastHandledInstance = instanceId;
                        }
                        return response.getBody();
                    } catch (TournamentNotFoundException ex) {
                        throw ex;
                    } catch (RuntimeException ex) {
                        lastFailure = ex;
                        if (isTimeoutCause(ex)) {
                            log.warn("[TIMEOUT] Provider {} timed out loading tournamentId={} (no retry on slow timeout): {}",
                                    tournamentServiceUrl, tournamentId, ex.getMessage());
                            throw ex;
                        }
                    }
                }
                throw lastFailure != null ? lastFailure : new IllegalStateException("Unknown provider error");
            });
        } catch (TournamentNotFoundException ex) {
            return null;
        } catch (CallNotPermittedException ex) {
            throw circuitOpenException("loading tournamentId=" + tournamentId, ex);
        } catch (Exception ex) {
            throw mapProviderFailure("loading tournamentId=" + tournamentId, ex);
        }
    }

    public java.util.List<Map<String, Object>> getCompetitionsByTournament(Long tournamentId) {
        if (tournamentId == null) {
            return java.util.Collections.emptyList();
        }
        try {
            var requestSpec = tournamentRestClient.get()
                    .uri("/api/v1/competitions?tournamentId={id}", tournamentId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            java.util.List<Map<String, Object>> list = requestSpec.retrieve()
                    .body(new ParameterizedTypeReference<java.util.List<Map<String, Object>>>() {});
            return list != null ? list : java.util.Collections.emptyList();
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tournament Service is unavailable when loading competitions for Tournament ID: " + tournamentId,
                    ex
            );
        }
    }

    public Map<String, Object> getCompetitionById(Long competitionId) {
        try {
            var requestSpec = tournamentRestClient.get()
                    .uri("/api/v1/competitions/{id}", competitionId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            return requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Competition not found with id: " + competitionId);
                    })
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tournament Service is unavailable when verifying Competition ID: " + competitionId,
                    ex
            );
        }
    }

    public Map<String, Object> getTeamById(Long teamId) {
        try {
            var requestSpec = teamRestClient.get()
                    .uri("/api/v1/teams/{id}", teamId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            return requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Team not found with id: " + teamId);
                    })
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Team Service (TEAM-SERVICE) is unavailable via Service Discovery",
                    ex
            );
        }
    }

    public Map<String, Object> getAthleteById(Long athleteId) {
        try {
            var requestSpec = athleteRestClient.get()
                    .uri("/api/v1/athletes/{id}", athleteId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            return requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Athlete not found with id: " + athleteId);
                    })
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Athlete Service (ATHLETE-SERVICE) is unavailable via Service Discovery",
                    ex
            );
        }
    }

    public Map<String, Object> getSportById(Long sportId) {
        if (sportId == null) {
            return null;
        }
        try {
            var requestSpec = tournamentRestClient.get()
                    .uri("/api/v1/sports/{id}", sportId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            return requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Sport not found with id: " + sportId);
                    })
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tournament Service is unavailable when verifying Sport ID: " + sportId,
                    ex
            );
        }
    }

    public Map<String, Object> getCompetitionRule(Long competitionId) {
        if (competitionId == null) {
            return null;
        }
        try {
            var requestSpec = tournamentRestClient.get()
                    .uri("/api/v1/competitions/{id}/rule", competitionId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            return requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Rule not found for competition: " + competitionId);
                    })
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (ResourceNotFoundException ex) {
            return null;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tournament Service is unavailable when loading CompetitionRule for Competition ID: " + competitionId,
                    ex
            );
        }
    }

    public Map<String, Object> getCompetitionFormat(Long competitionId) {
        if (competitionId == null) {
            return null;
        }
        try {
            var requestSpec = tournamentRestClient.get()
                    .uri("/api/v1/competitions/{id}/format", competitionId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            return requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Format not found for competition: " + competitionId);
                    })
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (ResourceNotFoundException ex) {
            return null;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tournament Service is unavailable when loading CompetitionFormat for Competition ID: " + competitionId,
                    ex
            );
        }
    }

    public List<Map<String, Object>> getResultsByMatchIds(Collection<Long> matchIds) {
        if (matchIds == null || matchIds.isEmpty()) {
            return Collections.emptyList();
        }
        String joined = matchIds.stream()
                .filter(java.util.Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .collect(java.util.stream.Collectors.joining(","));
        if (joined.isBlank()) {
            return Collections.emptyList();
        }
        try {
            var requestSpec = resultRestClient.get()
                    .uri("/api/v1/results/by-matches?matchIds={ids}", joined);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            List<Map<String, Object>> list = requestSpec.retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
            return list != null ? list : Collections.emptyList();
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Result Service (RESULT-SERVICE) is unavailable when loading results for knockout bracket progression",
                    ex
            );
        }
    }

    public List<Map<String, Object>> getTeamMembers(Long teamId) {
        if (teamId == null) {
            return Collections.emptyList();
        }
        try {
            var requestSpec = teamRestClient.get()
                    .uri("/api/v1/teams/{id}/members", teamId);
            String authHeader = getCurrentAuthHeader();
            if (authHeader != null && !authHeader.isBlank()) {
                requestSpec.header("Authorization", authHeader);
            }
            List<Map<String, Object>> list = requestSpec.retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Team not found with id: " + teamId);
                    })
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
            return list != null ? list : Collections.emptyList();
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Team Service is unavailable when loading members for Team ID: " + teamId,
                    ex
            );
        }
    }

    public Map<String, Object> discoverTournamentInstance() {
        try {
            return executeWithCircuitBreaker(() -> {
                RuntimeException lastFailure = null;
                for (int attempt = 1; attempt <= 2; attempt++) {
                    try {
                        var reqSpec = tournamentRestClient.get().uri("/api/v1/instance-info");
                        propagateTestDelayHeader(reqSpec);
                        Map<String, Object> providerInfo = reqSpec.retrieve()
                                .body(new ParameterizedTypeReference<Map<String, Object>>() {});

                        Map<String, Object> result = new LinkedHashMap<>();
                        result.put("consumerService", "MATCH-SERVICE");
                        result.put("discoveryTarget", tournamentServiceUrl);
                        result.put("circuitBreakerState", tournamentCircuitBreaker.getState().name());
                        result.put("fallbackUsed", false);
                        result.put("providerInstance", providerInfo);
                        if (providerInfo != null && providerInfo.get("instanceId") != null) {
                            this.lastHandledInstance = String.valueOf(providerInfo.get("instanceId"));
                        }
                        return result;
                    } catch (RuntimeException ex) {
                        lastFailure = ex;
                        if (isTimeoutCause(ex)) {
                            throw ex;
                        }
                    }
                }
                throw lastFailure != null ? lastFailure : new IllegalStateException("Discovery error");
            });
        } catch (CallNotPermittedException ex) {
            throw circuitOpenException("discovering tournament-service instance", ex);
        } catch (Exception ex) {
            log.warn("Provider {} discovery failed via Eureka/LoadBalancer: {}",
                    tournamentServiceUrl, ex.getMessage());
            throw mapProviderFailure("discovering tournament-service instance", ex);
        }
    }

    /**
     * Graceful Degraded Fallback cho tac vu doc khong chi mang (TH9-TH10):
     * Tra ve thong tin degraded + trang thai Circuit Breaker thay vi loi 503 khi Provider gian doan.
     */
    public Map<String, Object> discoverTournamentInstanceSafe() {
        try {
            Map<String, Object> live = discoverTournamentInstance();
            live.put("status", "LIVE");
            return live;
        } catch (ResponseStatusException ex) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("consumerService", "MATCH-SERVICE");
            fallback.put("discoveryTarget", tournamentServiceUrl);
            fallback.put("status", "DEGRADED_FALLBACK");
            fallback.put("fallbackUsed", true);
            fallback.put("circuitBreakerState", tournamentCircuitBreaker.getState().name());
            fallback.put("cachedLastInstance", lastHandledInstance);
            fallback.put("reason", ex.getReason());
            return fallback;
        }
    }

    public Map<String, Object> getResilienceStatus() {
        CircuitBreaker.Metrics m = tournamentCircuitBreaker.getMetrics();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("circuitBreakerName", tournamentCircuitBreaker.getName());
        status.put("state", tournamentCircuitBreaker.getState().name());
        status.put("failureRate", m.getFailureRate());
        status.put("numberOfBufferedCalls", m.getNumberOfBufferedCalls());
        status.put("numberOfSuccessfulCalls", m.getNumberOfSuccessfulCalls());
        status.put("numberOfFailedCalls", m.getNumberOfFailedCalls());
        status.put("numberOfNotPermittedCalls", m.getNumberOfNotPermittedCalls());
        status.put("lastHandledInstance", lastHandledInstance);
        return status;
    }

    public String getCircuitBreakerState() {
        return tournamentCircuitBreaker.getState().name();
    }

    public String getLastHandledInstance() {
        return lastHandledInstance;
    }

    private <T> T executeWithCircuitBreaker(Supplier<T> supplier) {
        return tournamentCircuitBreaker.executeSupplier(supplier);
    }

    private ResponseStatusException circuitOpenException(String action, CallNotPermittedException ex) {
        log.warn("[CIRCUIT_BREAKER_OPEN] Fail-fast rejected call while {}: {}", action, ex.getMessage());
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "CircuitBreaker 'tournamentService' is OPEN (fail-fast): Tournament Service tạm thời bị ngắt mạch để bảo vệ hệ thống",
                ex
        );
    }

    private ResponseStatusException mapProviderFailure(String action, Exception ex) {
        if (isTimeoutCause(ex)) {
            log.warn("Provider {} timeout while {}: {}", tournamentServiceUrl, action, ex.getMessage());
            return new ResponseStatusException(
                    HttpStatus.GATEWAY_TIMEOUT,
                    "Tournament Service (TOURNAMENT-SERVICE) timed out while " + action,
                    ex
            );
        }
        log.warn("Provider {} unavailable while {}: {}", tournamentServiceUrl, action, ex.getMessage());
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Tournament Service (TOURNAMENT-SERVICE) is temporarily unavailable via Service Discovery",
                ex
        );
    }

    private static boolean isTimeoutCause(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof HttpTimeoutException
                    || cursor instanceof SocketTimeoutException
                    || cursor instanceof TimeoutException) {
                return true;
            }
            String msg = cursor.getMessage();
            if (msg != null && (msg.toLowerCase().contains("timed out") || msg.toLowerCase().contains("timeout"))) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private void applyIncomingContextHeaders(RestClient.RequestHeadersSpec<?> requestSpec) {
        String authHeader = getCurrentHeader("Authorization");
        if (authHeader != null && !authHeader.isBlank()) {
            requestSpec.header("Authorization", authHeader);
        }
        propagateTestDelayHeader(requestSpec);
    }

    private void propagateTestDelayHeader(RestClient.RequestHeadersSpec<?> requestSpec) {
        String delayHeader = getCurrentHeader(TEST_DELAY_HEADER);
        if (delayHeader != null && delayHeader.matches("\\d{1,5}")) {
            requestSpec.header(TEST_DELAY_HEADER, delayHeader);
        }
    }

    private String getCurrentAuthHeader() {
        return getCurrentHeader("Authorization");
    }

    private String getCurrentHeader(String headerName) {
        var requestAttributes = RequestContextHolder.getRequestAttributes();
        if (requestAttributes instanceof ServletRequestAttributes servletRequestAttributes) {
            HttpServletRequest request = servletRequestAttributes.getRequest();
            return request.getHeader(headerName);
        }
        return null;
    }

    public static class TournamentNotFoundException extends RuntimeException {
    }
}
