
package com.divyansh.chronix.controller;

import com.divyansh.chronix.dto.ExecutionMetricsResponse;
import com.divyansh.chronix.dto.JobExecutionResponse;
import com.divyansh.chronix.dto.JobRunMetricsResponse;
import com.divyansh.chronix.dto.JobRunResponse;
import com.divyansh.chronix.dto.JobStatisticsResponse;
import com.divyansh.chronix.service.JobExecutionService;
import com.divyansh.chronix.service.JobRunMetricsService;
import com.divyansh.chronix.service.JobRunService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class JobExecutionController {

    private final JobExecutionService jobExecutionService;
    private final JobRunMetricsService jobRunMetricsService;
    private final JobRunService jobRunService;

    public JobExecutionController(
            JobExecutionService jobExecutionService,
            JobRunMetricsService jobRunMetricsService,
            JobRunService jobRunService
    ) {
        this.jobExecutionService = jobExecutionService;
        this.jobRunMetricsService = jobRunMetricsService;
        this.jobRunService = jobRunService;
    }

    @GetMapping("/executions")
    public List<JobExecutionResponse> getAllExecutions() {
        return jobExecutionService.getAllExecutions();
    }

    @GetMapping("/jobs/{jobId}/executions")
    public List<JobExecutionResponse> getJobExecutions(
            @PathVariable Long jobId
    ) {
        return jobExecutionService.getExecutionsByJobId(jobId);
    }

    @GetMapping("/executions/metrics")
    public ExecutionMetricsResponse getExecutionMetrics() {
        return jobExecutionService.getExecutionMetrics();
    }

    @GetMapping("/jobs/{jobId}/executions/metrics")
    public ExecutionMetricsResponse getExecutionMetricsByJobId(
            @PathVariable Long jobId
    ) {
        return jobExecutionService.getExecutionMetricsByJobId(jobId);
    }

    @GetMapping("/jobs/{jobId}/statistics")
    public JobStatisticsResponse getJobStatistics(
            @PathVariable Long jobId
    ) {
        return jobExecutionService.getJobStatistics(jobId);
    }

    @GetMapping("/runs")
    public List<JobRunResponse> getAllRuns() {
        return jobRunService.getAllRuns();
    }

    @GetMapping("/runs/{runId}")
    public JobRunResponse getRunById(
            @PathVariable Long runId
    ) {
        return jobRunService.getRunById(runId);
    }

    @GetMapping("/jobs/{jobId}/runs")
    public List<JobRunResponse> getRunsByJobId(
            @PathVariable Long jobId
    ) {
        return jobRunService.getRunsByJobId(jobId);
    }

    // Final outcomes of job runs, counted independently of retries.
    @GetMapping("/runs/metrics")
    public JobRunMetricsResponse getJobRunMetrics() {
        return jobRunMetricsService.getMetrics();
    }
}
