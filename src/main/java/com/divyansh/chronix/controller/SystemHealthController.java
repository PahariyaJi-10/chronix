package com.divyansh.chronix.controller;

import com.divyansh.chronix.dto.ExecutorMetricsResponse;
import com.divyansh.chronix.service.ExecutorMetricsService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Gauge;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.net.HttpURLConnection;
import java.net.URL;
import java.sql.Connection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemHealthController {

    private final DataSource dataSource;
    private final ExecutorMetricsService executorMetricsService;
    private final MeterRegistry meterRegistry;

    @Value("${chronix.system.peer-url:http://chronix-2:8080/api/health}")
    private String peerUrl;

    @Value("${chronix.system.prometheus-url:http://prometheus:9090/-/healthy}")
    private String prometheusUrl;

    @Value("${chronix.system.grafana-url:http://grafana:3000/api/health}")
    private String grafanaUrl;

    public SystemHealthController(
            DataSource dataSource,
            ExecutorMetricsService executorMetricsService,
            MeterRegistry meterRegistry) {
        this.dataSource = dataSource;
        this.executorMetricsService = executorMetricsService;
        this.meterRegistry = meterRegistry;
    }

    @GetMapping("/health")
    public Map<String, Object> getSystemHealth() {
        boolean databaseUp = checkDatabase();
        boolean peerUp = checkEndpoint(peerUrl, true);
        boolean prometheusUp = checkEndpoint(prometheusUrl, false);
        boolean grafanaUp = checkEndpoint(grafanaUrl, false);

        List<Map<String, String>> services = List.of(
                service("Chronix API", "UP", "Current application instance"),
                service("PostgreSQL", databaseUp ? "UP" : "DOWN",
                        databaseUp ? "Database connection successful" : "Database connection failed"),
                service("Chronix Instance 2", peerUp ? "UP" : "DOWN",
                        peerUp ? "Peer instance responded successfully" : "Peer instance unavailable"),
                service("Prometheus", prometheusUp ? "UP" : "DOWN",
                        prometheusUp ? "Metrics server is responding" : "Metrics server unavailable"),
                service("Grafana", grafanaUp ? "UP" : "DOWN",
                        grafanaUp ? "Dashboard service is responding" : "Dashboard service unavailable")
        );

        boolean allUp = databaseUp && peerUp && prometheusUp && grafanaUp;

        ExecutorMetricsResponse executor =
                executorMetricsService.getExecutorMetrics();

        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("heapUsedBytes", gaugeValue("jvm.memory.used", "area", "heap"));
        jvm.put("heapMaxBytes", gaugeValue("jvm.memory.max", "area", "heap"));
        jvm.put("cpuUsagePercent",
                gaugeValue("process.cpu.usage", null, null) * 100.0);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", allUp ? "UP" : "DEGRADED");
        response.put("checkedAt", Instant.now().toString());
        response.put("services", services);
        response.put("executor", executor);
        response.put("jvm", jvm);

        return response;
    }

    private boolean checkDatabase() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(2);
        } catch (Exception exception) {
            return false;
        }
    }

    private boolean checkEndpoint(String endpoint, boolean checkApplicationStatus) {
        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(2000);

            int statusCode = connection.getResponseCode();

            if (statusCode < 200 || statusCode >= 300) {
                return false;
            }

            if (!checkApplicationStatus) {
                return true;
            }

            String body = new String(
                    connection.getInputStream().readAllBytes()
            );

            return body.contains("\"status\":\"UP\"");

        } catch (Exception exception) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private double gaugeValue(String name, String tagKey, String tagValue) {
        var search = meterRegistry.find(name);

        if (tagKey != null) {
            search = search.tag(tagKey, tagValue);
        }

        Gauge gauge = search.gauge();

        return gauge == null ? 0.0 : gauge.value();
    }

    private Map<String, String> service(
            String name,
            String status,
            String detail) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("status", status);
        result.put("detail", detail);
        return result;
    }
}