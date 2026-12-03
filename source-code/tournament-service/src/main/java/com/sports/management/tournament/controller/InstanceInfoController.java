package com.sports.management.tournament.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class InstanceInfoController {

    private static final Logger log = LoggerFactory.getLogger(InstanceInfoController.class);

    @Value("${spring.application.name:tournament-service}")
    private String applicationName;

    @Value("${server.port:8081}")
    private int serverPort;

    @Value("${app.test.fault-injection.enabled:false}")
    private boolean testFaultInjectionEnabled;

    @GetMapping({"/api/v1/instance-info", "/api/v1/tournaments/instance-info"})
    public ResponseEntity<Map<String, Object>> getInstanceInfo(
            @RequestHeader(value = "X-Test-Delay-Ms", required = false) String testDelayHeader) {
        String instanceId = applicationName + ":" + serverPort;
        if (testFaultInjectionEnabled && testDelayHeader != null && testDelayHeader.matches("\\d{1,5}")) {
            long clamped = Math.max(0L, Math.min(Long.parseLong(testDelayHeader), 10000L));
            if (clamped > 0L) {
                log.warn("[TEST_FAULT_INJECTION] [{}] Delaying /api/v1/instance-info by {}ms", instanceId, clamped);
                try {
                    Thread.sleep(clamped);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("serviceName", applicationName.toUpperCase());
        info.put("instanceId", instanceId);
        info.put("instancePort", serverPort);
        info.put("port", serverPort);
        info.put("status", "UP");
        info.put("timestamp", LocalDateTime.now().toString());
        return ResponseEntity.ok(info);
    }
}
