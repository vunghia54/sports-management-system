package com.sports.management.match.config;

import com.sports.management.exception.ResourceNotFoundException;
import com.sports.management.match.client.TournamentClient;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Cau hinh Resilience4j Circuit Breaker cho loi goi tu match-service sang tournament-service (TH9-TH10).
 * Chi tinh loi ha tang (timeout, connection refused, 5xx) de mo mach; bo qua loi nghiep vu 404.
 */
@Configuration
public class ResilienceConfig {

    private static final Logger log = LoggerFactory.getLogger(ResilienceConfig.class);

    public static final String TOURNAMENT_CB_NAME = "tournamentService";

    @Value("${resilience.tournament.sliding-window-size:6}")
    private int slidingWindowSize;

    @Value("${resilience.tournament.minimum-number-of-calls:4}")
    private int minimumNumberOfCalls;

    @Value("${resilience.tournament.failure-rate-threshold:50}")
    private float failureRateThreshold;

    @Value("${resilience.tournament.wait-duration-open-seconds:15}")
    private long waitDurationOpenSeconds;

    @Value("${resilience.tournament.permitted-half-open-calls:2}")
    private int permittedHalfOpenCalls;

    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry(
            @Autowired(required = false) MeterRegistry meterRegistry) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(Math.max(2, slidingWindowSize))
                .minimumNumberOfCalls(Math.max(2, minimumNumberOfCalls))
                .failureRateThreshold(failureRateThreshold)
                .waitDurationInOpenState(Duration.ofSeconds(Math.max(5, waitDurationOpenSeconds)))
                .permittedNumberOfCallsInHalfOpenState(Math.max(1, permittedHalfOpenCalls))
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .ignoreExceptions(
                        TournamentClient.TournamentNotFoundException.class,
                        ResourceNotFoundException.class
                )
                .build();

        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(config);
        if (meterRegistry != null) {
            TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meterRegistry);
        }
        return registry;
    }

    @Bean(TOURNAMENT_CB_NAME)
    public CircuitBreaker tournamentCircuitBreaker(CircuitBreakerRegistry registry) {
        CircuitBreaker cb = registry.circuitBreaker(TOURNAMENT_CB_NAME);
        cb.getEventPublisher().onStateTransition(event ->
                log.warn("[CIRCUIT_BREAKER] {} state transition: {}",
                        TOURNAMENT_CB_NAME, event.getStateTransition()));
        cb.getEventPublisher().onCallNotPermitted(event ->
                log.warn("[CIRCUIT_BREAKER_OPEN] {} rejected call (fail-fast)", TOURNAMENT_CB_NAME));
        return cb;
    }
}
