
package com.divyansh.chronix;

import com.divyansh.chronix.dto.ExecutionMetricsResponse;
import com.divyansh.chronix.dto.JobExecutionResponse;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.exception.JobNotFoundException;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.WorkspaceRepository;
import com.divyansh.chronix.service.JobExecutionService;
import com.divyansh.chronix.service.JobService;
import com.divyansh.chronix.service.auth.CurrentWorkspaceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest
class JobExecutionSoftDeleteIntegrationTest {

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private JobExecutionService jobExecutionService;

    @Autowired
    private JobExecutionRepository jobExecutionRepository;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobService jobService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private CurrentWorkspaceService currentWorkspaceService;

    @BeforeEach
    void configureTestWorkspace() {
        when(currentWorkspaceService.getCurrentWorkspace())
                .thenReturn(getOrCreateLegacyWorkspace());
    }

    // =========================================================
    // TEST 1: Deleted job executions must not appear globally
    // =========================================================

    @Test
    void deletedJobExecutionsShouldNotAppearInGlobalHistory() {

        Job activeJob = createJob("Active Execution History Test");
        Job deletedJob = createJob("Deleted Execution History Test");

        Long activeJobId = activeJob.getId();
        Long deletedJobId = deletedJob.getId();

        try {

            createExecution(activeJob);
            createExecution(deletedJob);

            int expectedVisibleCount =
                    jobExecutionService.getAllExecutions().size();

            jobService.deleteJob(deletedJobId);

            List<JobExecutionResponse> executions =
                    jobExecutionService.getAllExecutions();

            assertEquals(
                    expectedVisibleCount - 1,
                    executions.size(),
                    "Deleted job execution should disappear from global history"
            );

        } finally {
            cleanup(activeJobId);
            cleanup(deletedJobId);
        }
    }

    // =========================================================
    // TEST 2: Deleted jobs must not contribute to global metrics
    // =========================================================

    @Test
    void deletedJobExecutionsShouldNotContributeToGlobalMetrics() {

        Job activeJob = createJob("Active Metrics Test");
        Job deletedJob = createJob("Deleted Metrics Test");

        Long activeJobId = activeJob.getId();
        Long deletedJobId = deletedJob.getId();

        try {

            ExecutionMetricsResponse before =
                    jobExecutionService.getExecutionMetrics();

            createExecution(activeJob);
            createExecution(deletedJob);

            jobService.deleteJob(deletedJobId);

            ExecutionMetricsResponse after =
                    jobExecutionService.getExecutionMetrics();

            assertEquals(
                    before.getTotalExecutions() + 1,
                    after.getTotalExecutions(),
                    "Only the active job execution should contribute to metrics"
            );

            assertEquals(
                    before.getSuccessfulExecutions() + 1,
                    after.getSuccessfulExecutions()
            );

        } finally {
            cleanup(activeJobId);
            cleanup(deletedJobId);
        }
    }

    // =========================================================
    // TEST 3: Per-job execution APIs must reject deleted jobs
    // =========================================================

    @Test
    void deletedJobShouldNotBeAccessibleThroughExecutionEndpoints() {

        Job job = createJob("Deleted Per Job Metrics Test");

        Long jobId = job.getId();

        try {

            createExecution(job);

            jobService.deleteJob(jobId);

            assertThrows(
                    JobNotFoundException.class,
                    () -> jobExecutionService.getExecutionsByJobId(jobId)
            );

            assertThrows(
                    JobNotFoundException.class,
                    () -> jobExecutionService.getExecutionMetricsByJobId(jobId)
            );

            assertThrows(
                    JobNotFoundException.class,
                    () -> jobExecutionService.getJobStatistics(jobId)
            );

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // HELPER: Create a job
    // =========================================================

    private Job createJob(String name) {

        Job job = new Job();

        job.setWorkspace(getOrCreateLegacyWorkspace());

        LocalDateTime now = LocalDateTime.now();

        job.setName(name);
        job.setStatus(JobStatus.PENDING);
        job.setScheduleType(ScheduleType.ONE_TIME);
        job.setScheduledAt(now.plusDays(1));
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        job.setRetryCount(0);
        job.setPayload("SUCCESS");

        return jobRepository.saveAndFlush(job);
    }

    // =========================================================
    // HELPER: Create a completed execution
    // =========================================================

    private void createExecution(Job job) {

        LocalDateTime startedAt = LocalDateTime.now().minusSeconds(5);
        LocalDateTime finishedAt = LocalDateTime.now();

        JobExecution execution = new JobExecution();

        execution.setJob(job);
        execution.setStatus(JobStatus.COMPLETED);
        execution.setStartedAt(startedAt);
        execution.setFinishedAt(finishedAt);
        execution.setAttemptNumber(1);

        jobExecutionRepository.saveAndFlush(execution);
    }

    // =========================================================
    // HELPER: Clean up test data
    // =========================================================

    private void cleanup(Long jobId) {

        jdbcTemplate.update(
                "DELETE FROM job_audit_logs WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM dead_letter_jobs WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM job_executions WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM job_locks WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM job_runs WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM jobs WHERE id = ?",
                jobId
        );
    }

    private com.divyansh.chronix.entity.Workspace getOrCreateLegacyWorkspace() {
        return workspaceRepository.findBySlug("legacy")
                .orElseGet(() -> {
                    com.divyansh.chronix.entity.Workspace workspace =
                            new com.divyansh.chronix.entity.Workspace();

                    workspace.setSlug("legacy");
                    workspace.setName("Legacy Chronix Workspace");
                    workspace.setSystemWorkspace(true);
                    workspace.setCreatedAt(LocalDateTime.now());

                    return workspaceRepository.saveAndFlush(workspace);
                });
    }
}
