
package com.divyansh.chronix;

import com.divyansh.chronix.entity.DeadLetterJob;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobRunTriggerType;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.exception.JobNotFoundException;
import com.divyansh.chronix.executor.JobExecutor;
import com.divyansh.chronix.repository.DeadLetterJobRepository;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.JobRunRepository;
import com.divyansh.chronix.repository.WorkspaceRepository;
import com.divyansh.chronix.service.DeadLetterJobService;
import com.divyansh.chronix.service.JobService;
import com.divyansh.chronix.service.auth.CurrentWorkspaceService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest
class JobExecutionFlowIntegrationTest {

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private JobExecutor jobExecutor;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobRunRepository jobRunRepository;

    @Autowired
    private JobExecutionRepository jobExecutionRepository;

    @Autowired
    private JobService jobService;

    @Autowired
    private DeadLetterJobService deadLetterJobService;

    @Autowired
    private DeadLetterJobRepository deadLetterJobRepository;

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
    // TEST 1: Successful execution and lock release
    // =========================================================

    @Test
    void successfulJobShouldCompleteAndReleaseLock() throws Exception {

        Job job = createJob("Successful Integration Test", "SUCCESS");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            jobExecutor.execute(job, run);

            JobExecution execution = waitForAttempt(run.getId(), 1);

            Job savedJob = jobRepository.findById(jobId).orElseThrow();

            JobRun savedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, savedJob.getStatus());
            assertEquals(JobStatus.COMPLETED, execution.getStatus());
            assertEquals(JobRunStatus.COMPLETED, savedRun.getStatus());
            assertNotNull(execution.getFinishedAt());

            assertEquals(0, getLockCount(jobId));

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 2: Permanent failure and DLQ
    // =========================================================

    @Test
    void permanentlyFailingJobShouldMoveToDeadLetterQueue()
            throws Exception {

        Job job = createJob("Permanent Failure Test", "FAIL");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            for (int attempt = 1; attempt <= 3; attempt++) {

                Job currentJob = jobRepository.findById(jobId)
                        .orElseThrow();

                JobRun currentRun = jobRunRepository.findById(run.getId())
                        .orElseThrow();

                jobExecutor.execute(currentJob, currentRun);

                JobExecution execution =
                        waitForAttempt(run.getId(), attempt);

                assertEquals(JobStatus.FAILED, execution.getStatus());
                assertEquals(attempt, execution.getAttemptNumber());

                Job updatedJob = jobRepository.findById(jobId)
                        .orElseThrow();

                JobRun updatedRun = jobRunRepository.findById(run.getId())
                        .orElseThrow();

                assertEquals(attempt, updatedRun.getAttemptCount());
                assertEquals(attempt, updatedJob.getRetryCount());

                if (attempt < 3) {
                    assertEquals(JobRunStatus.PENDING, updatedRun.getStatus());
                    assertEquals(JobStatus.PENDING, updatedJob.getStatus());
                } else {
                    assertEquals(JobRunStatus.FAILED, updatedRun.getStatus());
                    assertEquals(JobStatus.FAILED, updatedJob.getStatus());
                }
            }

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobRunIdOrderByStartedAtDesc(run.getId());

            assertEquals(3, executions.size());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_run_id = ?",
                    Integer.class,
                    run.getId()
            );

            assertEquals(1, dlqCount);

            Integer attempts = jdbcTemplate.queryForObject(
                    "SELECT attempt_count FROM dead_letter_jobs WHERE job_run_id = ?",
                    Integer.class,
                    run.getId()
            );

            String errorMessage = jdbcTemplate.queryForObject(
                    "SELECT error_message FROM dead_letter_jobs WHERE job_run_id = ?",
                    String.class,
                    run.getId()
            );

            String payload = jdbcTemplate.queryForObject(
                    "SELECT payload FROM dead_letter_jobs WHERE job_run_id = ?",
                    String.class,
                    run.getId()
            );

            assertEquals(3, attempts);
            assertEquals("Simulated job failure", errorMessage);
            assertEquals("FAIL", payload);

            assertEquals(0, getLockCount(jobId));

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 3: Failed job recovers and completes on retry
    // =========================================================

    @Test
    void failedJobShouldRecoverAndCompleteOnRetry() throws Exception {

        Job job = createJob("Transient Failure Recovery Test", "FAIL");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            jobExecutor.execute(job, run);

            JobExecution firstExecution = waitForAttempt(run.getId(), 1);

            assertEquals(JobStatus.FAILED, firstExecution.getStatus());

            Job failedJob = jobRepository.findById(jobId).orElseThrow();

            JobRun failedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobStatus.PENDING, failedJob.getStatus());
            assertEquals(JobRunStatus.PENDING, failedRun.getStatus());
            assertEquals(1, failedJob.getRetryCount());
            assertEquals(1, failedRun.getAttemptCount());

            failedJob.setPayload("SUCCESS");
            jobRepository.saveAndFlush(failedJob);

            Job retryJob = jobRepository.findById(jobId).orElseThrow();

            JobRun retryRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            jobExecutor.execute(retryJob, retryRun);

            JobExecution secondExecution = waitForAttempt(run.getId(), 2);

            assertEquals(JobStatus.COMPLETED, secondExecution.getStatus());
            assertEquals(2, secondExecution.getAttemptNumber());

            Job completedJob = jobRepository.findById(jobId).orElseThrow();

            JobRun completedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, completedJob.getStatus());
            assertEquals(JobRunStatus.COMPLETED, completedRun.getStatus());
            assertEquals(1, completedJob.getRetryCount());
            assertEquals(2, completedRun.getAttemptCount());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_run_id = ?",
                    Integer.class,
                    run.getId()
            );

            assertEquals(0, dlqCount);
            assertEquals(0, getLockCount(jobId));

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 4: Timeout and lock release
    // =========================================================

    @Test
    void timedOutJobShouldFailAndReleaseLock() throws Exception {

        Job job = createJob("Job Timeout Integration Test", "TIMEOUT");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            jobExecutor.execute(job, run);

            JobExecution execution = waitForAttempt(run.getId(), 1);

            assertEquals(JobStatus.FAILED, execution.getStatus());
            assertNotNull(execution.getFinishedAt());

            assertEquals(
                    "Job execution timed out after 10 seconds",
                    execution.getErrorMessage()
            );

            Job updatedJob = jobRepository.findById(jobId).orElseThrow();

            JobRun updatedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobStatus.PENDING, updatedJob.getStatus());
            assertEquals(JobRunStatus.PENDING, updatedRun.getStatus());
            assertEquals(1, updatedJob.getRetryCount());
            assertEquals(1, updatedRun.getAttemptCount());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_run_id = ?",
                    Integer.class,
                    run.getId()
            );

            assertEquals(0, dlqCount);
            assertEquals(0, getLockCount(jobId));

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 5: Repeated timeout moves job to DLQ exactly once
    // =========================================================

    @Test
    void repeatedlyTimedOutJobShouldMoveToDeadLetterQueueExactlyOnce()
            throws Exception {

        Job job = createJob("Repeated Timeout Integration Test", "TIMEOUT");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            for (int attempt = 1; attempt <= 3; attempt++) {

                Job currentJob = jobRepository.findById(jobId)
                        .orElseThrow();

                JobRun currentRun = jobRunRepository.findById(run.getId())
                        .orElseThrow();

                jobExecutor.execute(currentJob, currentRun);

                JobExecution execution =
                        waitForAttempt(run.getId(), attempt);

                assertEquals(JobStatus.FAILED, execution.getStatus());
                assertEquals(attempt, execution.getAttemptNumber());

                assertEquals(
                        "Job execution timed out after 10 seconds",
                        execution.getErrorMessage()
                );

                Job updatedJob = jobRepository.findById(jobId)
                        .orElseThrow();

                JobRun updatedRun = jobRunRepository.findById(run.getId())
                        .orElseThrow();

                assertEquals(attempt, updatedJob.getRetryCount());
                assertEquals(attempt, updatedRun.getAttemptCount());

                if (attempt < 3) {
                    assertEquals(JobStatus.PENDING, updatedJob.getStatus());
                    assertEquals(JobRunStatus.PENDING, updatedRun.getStatus());
                } else {
                    assertEquals(JobStatus.FAILED, updatedJob.getStatus());
                    assertEquals(JobRunStatus.FAILED, updatedRun.getStatus());
                }
            }

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobRunIdOrderByStartedAtDesc(run.getId());

            assertEquals(3, executions.size());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_run_id = ?",
                    Integer.class,
                    run.getId()
            );

            assertEquals(1, dlqCount);

            Integer attempts = jdbcTemplate.queryForObject(
                    "SELECT attempt_count FROM dead_letter_jobs WHERE job_run_id = ?",
                    Integer.class,
                    run.getId()
            );

            assertEquals(3, attempts);

            String errorMessage = jdbcTemplate.queryForObject(
                    "SELECT error_message FROM dead_letter_jobs WHERE job_run_id = ?",
                    String.class,
                    run.getId()
            );

            assertEquals(
                    "Job execution timed out after 10 seconds",
                    errorMessage
            );

            String payload = jdbcTemplate.queryForObject(
                    "SELECT payload FROM dead_letter_jobs WHERE job_run_id = ?",
                    String.class,
                    run.getId()
            );

            assertEquals("TIMEOUT", payload);
            assertEquals(0, getLockCount(jobId));

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 6: Multiple workers cannot execute the same JobRun
    // simultaneously
    // =========================================================

    @Test
    void multipleWorkersShouldNotExecuteSameJobRunSimultaneously()
            throws Exception {

        Job job = createJob("Multi Worker Integration Test", "SUCCESS");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            CountDownLatch startSignal = new CountDownLatch(1);

            Thread worker1 = new Thread(() -> {
                try {
                    startSignal.await();

                    Job workerJob = jobRepository.findById(jobId)
                            .orElseThrow();

                    JobRun workerRun = jobRunRepository.findById(run.getId())
                            .orElseThrow();

                    jobExecutor.execute(workerJob, workerRun);

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });

            Thread worker2 = new Thread(() -> {
                try {
                    startSignal.await();

                    Job workerJob = jobRepository.findById(jobId)
                            .orElseThrow();

                    JobRun workerRun = jobRunRepository.findById(run.getId())
                            .orElseThrow();

                    jobExecutor.execute(workerJob, workerRun);

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });

            worker1.start();
            worker2.start();

            startSignal.countDown();

            worker1.join();
            worker2.join();

            JobExecution execution = waitForAttempt(run.getId(), 1);

            assertEquals(JobStatus.COMPLETED, execution.getStatus());

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobRunIdOrderByStartedAtDesc(run.getId());

            assertEquals(
                    1,
                    executions.size(),
                    "Only one worker should execute the same JobRun"
            );

            Job updatedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            JobRun updatedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, updatedJob.getStatus());
            assertEquals(JobRunStatus.COMPLETED, updatedRun.getStatus());

            assertEquals(0, getLockCount(jobId));

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 7: Soft deletion preserves execution and audit history
    // =========================================================

    @Test
    void softDeleteShouldPreserveExecutionAndAuditHistory()
            throws Exception {

        Job job = createJob("Soft Delete History Test", "SUCCESS");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            jobExecutor.execute(job, run);

            JobExecution execution = waitForAttempt(run.getId(), 1);

            assertEquals(JobStatus.COMPLETED, execution.getStatus());

            Integer runsBefore = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM job_runs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            Integer executionsBefore = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM job_executions WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            jobService.deleteJob(jobId);

            Job deletedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertNotNull(deletedJob.getDeletedAt());

            Integer runsAfter = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM job_runs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            Integer executionsAfter = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM job_executions WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            Integer deletedAuditCount = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM job_audit_logs
                    WHERE job_id = ?
                      AND action = 'JOB_DELETED'
                    """,
                    Integer.class,
                    jobId
            );

            assertEquals(runsBefore, runsAfter);
            assertEquals(executionsBefore, executionsAfter);
            assertEquals(1, deletedAuditCount);

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 8: Deletion rejected when JobRun is RUNNING
    // =========================================================

    @Test
    void deletionShouldBeRejectedWhenJobRunIsRunning() {

        Job job = createJob("Running JobRun Deletion Test", "SUCCESS");
        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            run.setStatus(JobRunStatus.RUNNING);
            jobRunRepository.saveAndFlush(run);

            assertThrows(
                    IllegalStateException.class,
                    () -> jobService.deleteJob(jobId)
            );

            Job unchangedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            JobRun unchangedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertNull(unchangedJob.getDeletedAt());

            assertEquals(
                    JobRunStatus.RUNNING,
                    unchangedRun.getStatus()
            );

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 9: Deletion rejected when JobExecution is RUNNING
    // =========================================================

    @Test
    void deletionShouldBeRejectedWhenJobExecutionIsRunning() {

        Job job = createJob(
                "Running Execution Deletion Test",
                "SUCCESS"
        );

        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            assertEquals(
                    JobRunStatus.PENDING,
                    run.getStatus()
            );

            JobExecution execution = new JobExecution();

            execution.setJob(job);
            execution.setJobRun(run);
            execution.setStatus(JobStatus.RUNNING);
            execution.setStartedAt(LocalDateTime.now());
            execution.setAttemptNumber(1);

            jobExecutionRepository.saveAndFlush(execution);

            assertThrows(
                    IllegalStateException.class,
                    () -> jobService.deleteJob(jobId)
            );

            Job unchangedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            JobExecution unchangedExecution =
                    jobExecutionRepository.findById(execution.getId())
                            .orElseThrow();

            JobRun unchangedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertNull(unchangedJob.getDeletedAt());

            assertEquals(
                    JobStatus.RUNNING,
                    unchangedExecution.getStatus()
            );

            assertEquals(
                    JobRunStatus.PENDING,
                    unchangedRun.getStatus()
            );

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 10: Deleted jobs cannot be dispatched
    // =========================================================

    @Test
    void deletedJobShouldNotBeDispatched() {

        Job job = createJob(
                "Deleted Job Dispatch Protection Test",
                "SUCCESS"
        );

        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            run.setScheduledFor(LocalDateTime.now().minusMinutes(1));
            jobRunRepository.saveAndFlush(run);

            List<JobRun> beforeDeletion =
                    jobRunRepository.findDispatchableRuns(
                            JobRunStatus.PENDING,
                            LocalDateTime.now(),
                            PageRequest.of(0, 100)
                    );

            assertTrue(
                    beforeDeletion.stream()
                            .anyMatch(candidate ->
                                    candidate.getId().equals(run.getId())
                            ),
                    "Pending run should initially be dispatchable"
            );

            jobService.deleteJob(jobId);

            List<JobRun> afterDeletion =
                    jobRunRepository.findDispatchableRuns(
                            JobRunStatus.PENDING,
                            LocalDateTime.now(),
                            PageRequest.of(0, 100)
                    );

            assertFalse(
                    afterDeletion.stream()
                            .anyMatch(candidate ->
                                    candidate.getId().equals(run.getId())
                            ),
                    "Deleted job's run must not appear in dispatchable runs"
            );

            LocalDateTime now = LocalDateTime.now();

            int claimed = jobRunRepository.claimDispatch(
                    run.getId(),
                    JobRunStatus.PENDING,
                    "integration-test-scheduler",
                    now,
                    now.plusMinutes(5)
            );

            assertEquals(
                    0,
                    claimed,
                    "A run belonging to a deleted job must not be claimed"
            );

            JobRun unchangedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobRunStatus.PENDING, unchangedRun.getStatus());
            assertNull(unchangedRun.getDispatchOwner());
            assertNull(unchangedRun.getDispatchUntil());

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // TEST 11: Deleted jobs cannot be reprocessed from the DLQ
    // =========================================================

    @Test
    void deletedJobShouldNotBeReprocessedFromDeadLetterQueue()
            throws Exception {

        Job job = createJob(
                "Deleted Job DLQ Reprocessing Protection Test",
                "FAIL"
        );

        Long jobId = job.getId();

        try {
            JobRun run = createRun(job);

            // Permanently fail the job to create a real DLQ entry.
            for (int attempt = 1; attempt <= 3; attempt++) {

                Job currentJob = jobRepository.findById(jobId)
                        .orElseThrow();

                JobRun currentRun = jobRunRepository.findById(run.getId())
                        .orElseThrow();

                jobExecutor.execute(currentJob, currentRun);

                JobExecution execution =
                        waitForAttempt(run.getId(), attempt);

                assertEquals(
                        JobStatus.FAILED,
                        execution.getStatus()
                );

                assertEquals(
                        attempt,
                        execution.getAttemptNumber()
                );
            }

            Job failedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            JobRun failedRun = jobRunRepository.findById(run.getId())
                    .orElseThrow();

            assertEquals(JobStatus.FAILED, failedJob.getStatus());
            assertEquals(JobRunStatus.FAILED, failedRun.getStatus());

            Integer dlqCountBeforeDeletion = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            assertEquals(1, dlqCountBeforeDeletion);

            Long deadLetterJobId = jdbcTemplate.queryForObject(
                    "SELECT id FROM dead_letter_jobs WHERE job_id = ?",
                    Long.class,
                    jobId
            );

            assertNotNull(deadLetterJobId);

            DeadLetterJob deadLetterJob =
                    deadLetterJobRepository.findById(deadLetterJobId)
                            .orElseThrow();

            assertEquals(
                    jobId,
                    deadLetterJob.getJob().getId()
            );

            Integer runsBeforeDeletion = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM job_runs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            Integer executionsBeforeDeletion = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM job_executions WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            jobService.deleteJob(jobId);

            Job deletedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertNotNull(deletedJob.getDeletedAt());

            assertThrows(
                    JobNotFoundException.class,
                    () -> deadLetterJobService.reprocessJob(deadLetterJobId)
            );

            assertTrue(
                    deadLetterJobRepository.existsById(deadLetterJobId),
                    "DLQ history must remain after the reprocessing attempt"
            );

            Integer dlqCountAfterReprocessingAttempt =
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                            Integer.class,
                            jobId
                    );

            assertEquals(1, dlqCountAfterReprocessingAttempt);

            Integer runsAfterReprocessingAttempt =
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM job_runs WHERE job_id = ?",
                            Integer.class,
                            jobId
                    );

            Integer executionsAfterReprocessingAttempt =
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM job_executions WHERE job_id = ?",
                            Integer.class,
                            jobId
                    );

            assertEquals(
                    runsBeforeDeletion,
                    runsAfterReprocessingAttempt
            );

            assertEquals(
                    executionsBeforeDeletion,
                    executionsAfterReprocessingAttempt
            );

            Integer deletedAuditCount = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM job_audit_logs
                    WHERE job_id = ?
                      AND action = 'JOB_DELETED'
                    """,
                    Integer.class,
                    jobId
            );

            assertEquals(1, deletedAuditCount);

        } finally {
            cleanup(jobId);
        }
    }

    // =========================================================
    // HELPER: Create a test Job
    // =========================================================

    private Job createJob(String name, String payload) {

        Job job = new Job();

        job.setWorkspace(getOrCreateLegacyWorkspace());

        job.setName(name);
        job.setStatus(JobStatus.PENDING);
        job.setScheduleType(ScheduleType.ONE_TIME);
        job.setScheduledAt(LocalDateTime.now().plusDays(1));
        job.setCreatedAt(LocalDateTime.now());
        job.setUpdatedAt(LocalDateTime.now());
        job.setRetryCount(0);
        job.setPayload(payload);

        return jobRepository.saveAndFlush(job);
    }

    // =========================================================
    // HELPER: Create a test JobRun
    // =========================================================

    private JobRun createRun(Job job) {

        LocalDateTime now = LocalDateTime.now();

        JobRun run = new JobRun();

        run.setJob(job);
        run.setStatus(JobRunStatus.PENDING);
        run.setTriggerType(JobRunTriggerType.MANUAL);
        run.setOccurrenceKey(
                "integration-test-" + UUID.randomUUID()
        );
        run.setScheduledFor(now.plusDays(1));
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        run.setAttemptCount(0);

        return jobRunRepository.saveAndFlush(run);
    }

    // =========================================================
    // HELPER: Wait for an execution attempt to finish
    // =========================================================

    private JobExecution waitForAttempt(
            Long jobRunId,
            int expectedAttempt
    ) throws InterruptedException {

        long deadline = System.nanoTime() + 60_000_000_000L;

        while (System.nanoTime() < deadline) {

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobRunIdOrderByStartedAtDesc(jobRunId);

            for (JobExecution execution : executions) {

                if (execution.getAttemptNumber() != null
                        && execution.getAttemptNumber() == expectedAttempt
                        && execution.getFinishedAt() != null
                        && execution.getStatus() != JobStatus.RUNNING) {

                    return execution;
                }
            }

            Thread.sleep(200);
        }

        fail(
                "Timed out waiting for attempt " + expectedAttempt
                        + " for JobRun " + jobRunId
        );

        return null;
    }

    // =========================================================
    // HELPER: Count active distributed locks
    // =========================================================

    private int getLockCount(Long jobId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM job_locks
                WHERE job_id = ?
                  AND expires_at > CURRENT_TIMESTAMP
                """,
                Integer.class,
                jobId
        );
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
