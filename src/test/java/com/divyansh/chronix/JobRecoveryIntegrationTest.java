
package com.divyansh.chronix;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.recovery.JobRecoveryService;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JobRecoveryIntegrationTest {

    @org.springframework.beans.factory.annotation.Autowired
    private com.divyansh.chronix.repository.WorkspaceRepository workspaceRepository;


    @Autowired
    private JobRecoveryService jobRecoveryService;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobExecutionRepository jobExecutionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

@Test
void runningJobWithActiveLockShouldNotBeRecovered() {

    LocalDateTime now = LocalDateTime.now();

    Job job = new Job();

    job.setWorkspace(getOrCreateLegacyWorkspace());
    job.setName("Active Lock Recovery Test " + UUID.randomUUID());
    job.setStatus(JobStatus.RUNNING);
    job.setScheduleType(ScheduleType.ONE_TIME);
    job.setScheduledAt(now.plusDays(1));
    job.setCreatedAt(now.minusMinutes(5));
    job.setUpdatedAt(now.minusMinutes(5));
    job.setRetryCount(0);
    job.setPayload("SUCCESS");

    job = jobRepository.saveAndFlush(job);

    Long jobId = job.getId();

    try {
        String worker = "healthy-worker-" + UUID.randomUUID();

        // Simulate a worker with a valid, unexpired lock.
        jdbcTemplate.update(
                """
                INSERT INTO job_locks
                    (job_id, locked_by, locked_at, expires_at)
                VALUES (?, ?, ?, ?)
                """,
                jobId,
                worker,
                now,
                now.plusMinutes(1)
        );

        jobRecoveryService.recoverAbandonedJobs();

        Job savedJob = jobRepository.findById(jobId)
                .orElseThrow();

        assertEquals(JobStatus.RUNNING, savedJob.getStatus());

        assertEquals(0, savedJob.getRetryCount());

    } finally {
        jdbcTemplate.update(
                "DELETE FROM job_locks WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM jobs WHERE id = ?",
                jobId
        );
    }
}

@Test
void repeatedlyAbandonedJobShouldMoveToDeadLetterQueue() {

    LocalDateTime now = LocalDateTime.now();

    Job job = new Job();

    job.setWorkspace(getOrCreateLegacyWorkspace());
    job.setName("Repeated Crash Recovery Test " + UUID.randomUUID());
    job.setStatus(JobStatus.RUNNING);
    job.setScheduleType(ScheduleType.ONE_TIME);
    job.setScheduledAt(now.plusDays(1));
    job.setCreatedAt(now.minusMinutes(5));
    job.setUpdatedAt(now.minusMinutes(5));
    job.setRetryCount(0);
    job.setPayload("SUCCESS");

    job = jobRepository.saveAndFlush(job);

    Long jobId = job.getId();

    try {
        String worker = "crashed-worker-" + UUID.randomUUID();

        // Insert an expired lock.
        jdbcTemplate.update(
                """
                INSERT INTO job_locks
                    (job_id, locked_by, locked_at, expires_at)
                VALUES (?, ?, ?, ?)
                """,
                jobId,
                worker,
                now.minusMinutes(5),
                now.minusMinutes(4)
        );

        // Simulate three consecutive worker crashes.
        for (int attempt = 1; attempt <= 3; attempt++) {

            Job currentJob = jobRepository.findById(jobId)
                    .orElseThrow();

            currentJob.setStatus(JobStatus.RUNNING);
            currentJob.setUpdatedAt(
                    LocalDateTime.now().minusMinutes(5)
            );

            jobRepository.saveAndFlush(currentJob);

            jobRecoveryService.recoverAbandonedJobs();

            Job recoveredJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(
                    attempt,
                    recoveredJob.getRetryCount()
            );

            if (attempt < 3) {
                assertEquals(
                        JobStatus.PENDING,
                        recoveredJob.getStatus()
                );
            } else {
                assertEquals(
                        JobStatus.FAILED,
                        recoveredJob.getStatus()
                );
            }
        }

        Integer dlqCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                Integer.class,
                jobId
        );

        assertEquals(1, dlqCount);

        Integer attemptCount = jdbcTemplate.queryForObject(
                "SELECT attempt_count FROM dead_letter_jobs WHERE job_id = ?",
                Integer.class,
                jobId
        );

        assertEquals(3, attemptCount);

        // Running recovery again must not create another DLQ record.
        jobRecoveryService.recoverAbandonedJobs();

        Integer finalDlqCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                Integer.class,
                jobId
        );

        assertEquals(1, finalDlqCount);

    } finally {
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
                "DELETE FROM jobs WHERE id = ?",
                jobId
        );
    }
}

    @Test
    void abandonedJobShouldBeRecoveredAfterLockExpires() {

        LocalDateTime now = LocalDateTime.now();

        Job job = new Job();

        job.setWorkspace(getOrCreateLegacyWorkspace());
        job.setName("Crash Recovery Test " + UUID.randomUUID());
        job.setStatus(JobStatus.RUNNING);
        job.setScheduleType(ScheduleType.ONE_TIME);
        job.setScheduledAt(now.plusDays(1));
        job.setCreatedAt(now.minusMinutes(5));
        job.setUpdatedAt(now.minusMinutes(5));
        job.setRetryCount(0);
        job.setPayload("SUCCESS");

        job = jobRepository.saveAndFlush(job);

        Long jobId = job.getId();

        try {
            JobExecution execution = new JobExecution();
            execution.setJob(job);
            execution.setStatus(JobStatus.RUNNING);
            execution.setStartedAt(now.minusMinutes(5));
            execution.setAttemptNumber(1);

            jobExecutionRepository.saveAndFlush(execution);

            // Simulate a worker whose distributed lock has expired.
            String worker = "crashed-worker-" + UUID.randomUUID();

            jdbcTemplate.update(
                    """
                    INSERT INTO job_locks
                        (job_id, locked_by, locked_at, expires_at)
                    VALUES (?, ?, ?, ?)
                    """,
                    jobId,
                    worker,
                    now.minusMinutes(5),
                    now.minusMinutes(4)
            );

            // Trigger recovery.
            jobRecoveryService.recoverAbandonedJobs();

            Job recoveredJob = jobRepository.findById(jobId)
                    .orElseThrow();

            JobExecution recoveredExecution =
                    jobExecutionRepository
                            .findByJobIdOrderByStartedAtDesc(jobId)
                            .get(0);

            assertEquals(
                    JobStatus.PENDING,
                    recoveredJob.getStatus()
            );

            assertEquals(
                    1,
                    recoveredJob.getRetryCount()
            );

            assertEquals(
                    JobStatus.FAILED,
                    recoveredExecution.getStatus()
            );

            assertNotNull(recoveredExecution.getFinishedAt());

            assertTrue(
                    recoveredExecution.getErrorMessage()
                            .contains("abandoned")
            );

            // Running recovery again must not increment retries again.
            jobRecoveryService.recoverAbandonedJobs();

            Job checkedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(1, checkedJob.getRetryCount());

        } finally {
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
                    "DELETE FROM jobs WHERE id = ?",
                    jobId
            );
        }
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
