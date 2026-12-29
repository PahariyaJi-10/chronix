
package com.divyansh.chronix.controller;

import com.divyansh.chronix.dto.ExecutionMetricsResponse;
import com.divyansh.chronix.dto.JobExecutionResponse;
import com.divyansh.chronix.dto.JobRunMetricsResponse;
import com.divyansh.chronix.dto.JobStatisticsResponse;
import com.divyansh.chronix.service.JobExecutionService;
import com.divyansh.chronix.service.JobRunMetricsService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class JobExecutionController {

    private final JobExecutionService jobExecutionService;
    private final JobRunMetricsService jobRunMetricsService;

    public JobExecutionController(
            JobExecutionService jobExecutionService,
            JobRunMetricsService jobRunMetricsService) {

        this.jobExecutionService = jobExecutionService;
        this.jobRunMetricsService = jobRunMetricsService;
    }

    @GetMapping("/executions")
    public List<JobExecutionResponse> getAllExecutions() {
        return jobExecutionService.getAllExecutions();
    }

    @GetMapping("/jobs/{jobId}/executions")
    public List<JobExecutionResponse> getJobExecutions(
            @PathVariable Long jobId) {
        return jobExecutionService.getExecutionsByJobId(jobId);
    }

    @GetMapping("/executions/metrics")
    public ExecutionMetricsResponse getExecutionMetrics() {
        return jobExecutionService.getExecutionMetrics();
    }

    @GetMapping("/jobs/{jobId}/executions/metrics")
    public ExecutionMetricsResponse getExecutionMetricsByJobId(
            @PathVariable Long jobId) {
        return jobExecutionService.getExecutionMetricsByJobId(jobId);
    }

    @GetMapping("/jobs/{jobId}/statistics")
    public JobStatisticsResponse getJobStatistics(
            @PathVariable Long jobId) {
        return jobExecutionService.getJobStatistics(jobId);
    }

    // Final outcomes of job runs, counted independently of retries.
    @GetMapping("/runs/metrics")
    public JobRunMetricsResponse getJobRunMetrics() {
        return jobRunMetricsService.getMetrics();
    }
}
