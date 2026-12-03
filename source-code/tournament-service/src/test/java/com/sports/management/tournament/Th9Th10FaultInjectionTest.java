package com.sports.management.tournament;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * TH9-TH10: Dam bao endpoint mo phong cham (fault-injection) bi khoa 404 mac dinh,
 * va Actuator probes (/actuator/health/liveness, /actuator/health/readiness, /actuator/metrics) hoat dong chuan.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:tour_th9_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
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
class Th9Th10FaultInjectionTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void testSlowEndpoint_isDisabledByDefaultAndReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/tournaments/test/slow?delayMs=200"))
                .andExpect(status().isNotFound());
    }

    @Test
    void actuatorLivenessReadinessAndCorrelationId_workCorrectly() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));

        mockMvc.perform(get("/api/v1/tournaments/hello")
                        .header("X-Correlation-Id", "th9-tour-trace-01"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "th9-tour-trace-01"))
                .andExpect(header().string("X-Request-Id", "th9-tour-trace-01"));
    }
}
