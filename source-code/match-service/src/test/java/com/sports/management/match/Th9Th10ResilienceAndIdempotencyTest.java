package com.sports.management.match;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sports.management.exception.ResourceNotFoundException;
import com.sports.management.match.client.TournamentClient;
import com.sports.management.match.model.Participant;
import com.sports.management.match.repository.IdempotencyRecordRepository;
import com.sports.management.match.repository.MatchRepository;
import com.sports.management.match.repository.ParticipantRepository;
import com.sports.management.messaging.producer.MatchEventProducer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * TH9-TH10 Automated Verification Suite:
 * - Idempotency-Key (CREATED / REPLAYED / 409 Conflict)
 * - Resilience4j Circuit Breaker (CLOSED -> OPEN fail-fast -> ignore 404 -> timeout 504 -> fallback)
 * - Correlation ID (X-Correlation-Id & X-Request-Id)
 * - Actuator Probes (/actuator/health/liveness, /actuator/info, /actuator/metrics, /actuator/env blocked)
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:match_th9_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "eureka.client.enabled=false",
        "eureka.client.register-with-eureka=false",
        "eureka.client.fetch-registry=false",
        "jwt.secret=SportsManagementSystemSuperSecretKeyWithAtLeast256BitsLongForHMACSHA256!"
})
@AutoConfigureMockMvc
class Th9Th10ResilienceAndIdempotencyTest {

    private static final String JWT_SECRET = "SportsManagementSystemSuperSecretKeyWithAtLeast256BitsLongForHMACSHA256!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private ParticipantRepository participantRepository;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @MockitoBean
    private TournamentClient tournamentClient;

    @MockitoBean
    private MatchEventProducer matchEventProducer;

    private Participant p1;
    private Participant p2;

    @BeforeEach
    void setUp() {
        idempotencyRecordRepository.deleteAll();
        matchRepository.deleteAll();
        participantRepository.deleteAll();

        p1 = participantRepository.save(new Participant(null, 10L, 1L, "TEAM", 101L, "Hà Nội FC", 1));
        p2 = participantRepository.save(new Participant(null, 10L, 2L, "TEAM", 102L, "Thể Công Viettel", 2));

        when(tournamentClient.tournamentExists(1L)).thenReturn(true);
        when(tournamentClient.getTournamentById(1L)).thenReturn(Map.of(
                "id", 1L,
                "name", "V.League 1",
                "organizerUsername", "organizer1",
                "startDate", "2026-10-01",
                "endDate", "2026-12-31"
        ));
        when(tournamentClient.getCompetitionById(10L)).thenReturn(Map.of(
                "id", 10L,
                "tournamentId", 1L,
                "name", "Bóng đá Nam V.League"
        ));
        when(tournamentClient.getLastHandledInstance()).thenReturn("tournament-service:8081");
        when(tournamentClient.getCircuitBreakerState()).thenReturn("CLOSED");
    }

    private String jwtFor(String username, String role) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(username)
                .claim("role", role)
                .expirationTime(new Date(System.currentTimeMillis() + 3600_000L))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(JWT_SECRET.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void idempotencyKey_replaysIdenticalPayloadAndRejectsDifferentPayload() throws Exception {
        String token = jwtFor("organizer1", "ROLE_ORGANIZER");
        String payload = """
                {
                  "tournamentId": 1,
                  "competitionId": 10,
                  "round": "Vòng TH9",
                  "participant1Id": %d,
                  "participant2Id": %d,
                  "matchTime": "2026-11-29T19:00:00",
                  "location": "SVĐ Mỹ Đình"
                }
                """.formatted(p1.getId(), p2.getId());

        // 1st request -> 201 CREATED
        var first = mockMvc.perform(post("/api/v1/matches")
                        .header("Authorization", token)
                        .header("Idempotency-Key", "idem-th9-match-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Status", "CREATED"))
                .andExpect(header().string("Idempotency-Key", "idem-th9-match-001"))
                .andReturn();

        assertEquals(1L, matchRepository.count());

        // 2nd duplicate request (same key + same payload) -> 200 REPLAYED, zero duplicate DB row!
        mockMvc.perform(post("/api/v1/matches")
                        .header("Authorization", token)
                        .header("Idempotency-Key", "idem-th9-match-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Status", "REPLAYED"))
                .andExpect(header().string("Idempotency-Key", "idem-th9-match-001"))
                .andExpect(jsonPath("$.round", is("Vòng TH9")));

        assertEquals(1L, matchRepository.count(), "Duplicate idempotent request must NOT insert a 2nd match");

        // 3rd request (same key + DIFFERENT payload) -> 409 Conflict!
        String differentPayload = payload.replace("SVĐ Mỹ Đình", "SVĐ Hàng Đẫy");
        mockMvc.perform(post("/api/v1/matches")
                        .header("Authorization", token)
                        .header("Idempotency-Key", "idem-th9-match-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(differentPayload))
                .andExpect(status().isConflict());
    }

    @Test
    void correlationIdHeader_isPropagatedToBothResponseHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/matches/hello")
                        .header("X-Correlation-Id", "th9-corr-trace-999"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "th9-corr-trace-999"))
                .andExpect(header().string("X-Request-Id", "th9-corr-trace-999"));
    }

    @Test
    void actuatorProbesAndMetricsExposed_whileEnvRemainsBlocked() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));

        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.app.stage", is("TH9-TH10")));

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isOk());

        // Sensitive /actuator/env must NEVER be publicly accessible
        int envStatus = mockMvc.perform(get("/actuator/env")).andReturn().getResponse().getStatus();
        assertTrue(envStatus == 401 || envStatus == 403 || envStatus == 404,
                "Expected /actuator/env to be blocked (401/403/404), got " + envStatus);
    }

    @Test
    void circuitBreaker_opensOnInfraFailures_ignores404_mapsTimeout504_andProvidesSafeFallback() {
        CircuitBreakerConfig cfg = CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .ignoreExceptions(TournamentClient.TournamentNotFoundException.class, ResourceNotFoundException.class)
                .build();
        CircuitBreaker cb = CircuitBreaker.of("tournamentService", cfg);

        AtomicInteger backendCalls = new AtomicInteger(0);
        RestClient.Builder failingBuilder = RestClient.builder().requestInterceptor((req, body, exec) -> {
            int n = backendCalls.incrementAndGet();
            if (req.getURI().getPath().endsWith("/999999")) {
                throw new TournamentClient.TournamentNotFoundException();
            }
            if (req.getURI().getPath().endsWith("/777")) {
                throw new RuntimeException("simulated read timeout", new HttpTimeoutException("request timed out"));
            }
            throw new RuntimeException("Connection refused #" + n);
        });

        TournamentClient realClient = new TournamentClient(
                failingBuilder,
                "http://tournament-service",
                "http://team-service",
                "http://athlete-service",
                "http://result-service",
                cb
        );

        // 1. 404 business errors must NEVER open the Circuit Breaker
        for (int i = 0; i < 6; i++) {
            assertFalse(realClient.tournamentExists(999999L));
        }
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState(), "404 must be ignored by CircuitBreaker");

        // 2. Timeout maps cleanly to 504 Gateway Timeout (and skips wasted retry on timeout!)
        int beforeTimeoutCalls = backendCalls.get();
        ResponseStatusException timeoutEx = assertThrows(ResponseStatusException.class,
                () -> realClient.tournamentExists(777L));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, timeoutEx.getStatusCode());
        assertEquals(beforeTimeoutCalls + 1, backendCalls.get(), "Timeout must NOT retry wastefully");

        // 3. Three more infra failures trip the Circuit Breaker to OPEN (4/4 failures >= 50%)
        for (int i = 0; i < 3; i++) {
            ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                    () -> realClient.tournamentExists(1L));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        }
        assertEquals(CircuitBreaker.State.OPEN, cb.getState(), "CircuitBreaker should now be OPEN");

        // 4. While OPEN, calls fail-fast with ZERO backend invocations!
        int callsWhenOpened = backendCalls.get();
        ResponseStatusException fastFailEx = assertThrows(ResponseStatusException.class,
                () -> realClient.tournamentExists(1L));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, fastFailEx.getStatusCode());
        assertTrue(fastFailEx.getReason() != null && fastFailEx.getReason().contains("OPEN"));
        assertEquals(callsWhenOpened, backendCalls.get(), "OPEN circuit must fail-fast without hitting backend");

        // 5. Safe fallback read endpoint returns graceful DEGRADED_FALLBACK
        Map<String, Object> fallback = realClient.discoverTournamentInstanceSafe();
        assertEquals("DEGRADED_FALLBACK", fallback.get("status"));
        assertEquals(Boolean.TRUE, fallback.get("fallbackUsed"));
        assertEquals("OPEN", fallback.get("circuitBreakerState"));
    }
}
