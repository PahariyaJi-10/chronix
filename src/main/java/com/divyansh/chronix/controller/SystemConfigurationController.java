package com.divyansh.chronix.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemConfigurationController {

    @Value("${spring.application.name:chronix}")
    private String applicationName;

    @Value("${info.app.version:1.0.0}")
    private String applicationVersion;

    @Value("${chronix.executor.core-pool-size:3}")
    private int corePoolSize;

    @Value("${chronix.executor.max-pool-size:5}")
    private int maxPoolSize;

    @Value("${chronix.executor.queue-capacity:100}")
    private int queueCapacity;

    @Value("${chronix.executor.job-timeout-seconds:10}")
    private int jobTimeoutSeconds;

    @Value("${chronix.execution.retention-days:30}")
    private int retentionDays;

    @Value("${chronix.job-lock.duration-seconds:60}")
    private int lockDurationSeconds;

    @GetMapping("/configuration")
    public Map<String, Object> getConfiguration() {

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("application", Map.of(
                "name", applicationName,
                "version", applicationVersion
        ));

        response.put("scheduler", Map.of(
                "maxOccurrencesPerCycle", 100,
                "dispatchIntervalSeconds", 10
        ));

        response.put("executor", Map.of(
                "corePoolSize", corePoolSize,
                "maxPoolSize", maxPoolSize,
                "queueCapacity", queueCapacity,
                "jobTimeoutSeconds", jobTimeoutSeconds
        ));

        response.put("reliability", Map.of(
                "maxRetries", 3,
                "lockDurationSeconds", lockDurationSeconds
        ));

        response.put("retention", Map.of(
                "executionHistoryDays", retentionDays
        ));

        return response;
    }
}