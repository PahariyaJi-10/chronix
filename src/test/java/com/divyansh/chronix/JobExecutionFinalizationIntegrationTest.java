
package com.divyansh.chronix;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.service.JobExecutionFinalizationService;
import com.divyansh.chronix.service.JobLockService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JobExecutionFinalizationIntegrationTest {

    @Autowired
    private JobLockService jobLockService;

    @Autowired
    private JobExecutionFinalizationService finalizationService;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobExecutionRepository jobExecutionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void staleWorkerMustNotFinalizeAfterAnotherWorkerAcquiresLock() {

        LocalDateTime now = LocalDateTime.now();

        Job job = new Job();
        job.setName("Fencing Finalization Test " + UUID.randomUUID());
        job.setStatus(JobStatus.RUNNING);
        job.setScheduleType(ScheduleType.ONE_TIME);
        job.setScheduledAt(now.plusDays(1));
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        job.setRetryCount(0);
        job.setPayload("SUCCESS");

        job = jobRepository.saveAndFlush(job);

        Long jobId = job.getId();

        String workerA = "worker-A-" + UUID.randomUUID();
        String workerB = "worker-B-" + UUID.randomUUID();

        try {

            // Worker A acquires the first lock.
            Long tokenA = jobLockService.acquireLock(jobId, workerA);

            assertNotNull(tokenA);

            // Worker A starts its execution.
            JobExecution executionA = new JobExecution();
            executionA.setJob(job);
            executionA.setStatus(JobStatus.RUNNING);
            executionA.setStartedAt(LocalDateTime.now());
            executionA.setAttemptNumber(1);

            assertTrue(
                    finalizationService.startExecution(
                            job,
                            executionA,
                            workerA,
                            tokenA
                    )
            );

            // Simulate Worker A crashing and its lock expiring.
            jdbcTemplate.update(
                    """
                    UPDATE job_locks
                    SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
                    WHERE job_id = ?
                    """,
                    jobId
            );

            // Worker B takes over the expired lock.
            Long tokenB = jobLockService.acquireLock(jobId, workerB);

            assertNotNull(tokenB);
            assertTrue(
                    tokenB > tokenA,
                    "New worker must receive a higher fencing token"
            );

            // Worker B starts its execution.
            JobExecution executionB = new JobExecution();
            executionB.setJob(job);
            executionB.setStatus(JobStatus.RUNNING);
            executionB.setStartedAt(LocalDateTime.now());
            executionB.setAttemptNumber(2);

            assertTrue(
                    finalizationService.startExecution(
                            job,
                            executionB,
                            workerB,
                            tokenB
                    )
            );

            // Old Worker A wakes up and tries to finalize.
            executionA.setStatus(JobStatus.FAILED);
            executionA.setErrorMessage(
                    "Stale worker attempted to finalize"
            );

            job.setStatus(JobStatus.FAILED);

            boolean staleWorkerResult =
                    finalizationService.finishExecution(
                            job,
                            executionA,
                            workerA,
                            tokenA
                    );

            assertFalse(
                    staleWorkerResult,
                    "Stale worker must not be allowed to finalize"
            );

            // Verify Worker A's rejected result was not persisted.
            Job jobAfterStaleAttempt = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(
                    JobStatus.RUNNING,
                    jobAfterStaleAttempt.getStatus()
            );

            JobExecution savedExecutionA =
                    jobExecutionRepository.findById(executionA.getId())
                            .orElseThrow();

            assertEquals(
                    JobStatus.RUNNING,
                    savedExecutionA.getStatus()
            );

            // Worker B completes successfully.
            Job currentJob = jobRepository.findById(jobId)
                    .orElseThrow();

            currentJob.setStatus(JobStatus.COMPLETED);
            executionB.setStatus(JobStatus.COMPLETED);

            boolean workerBResult =
                    finalizationService.finishExecution(
                            currentJob,
                            executionB,
                            workerB,
                            tokenB
                    );

            assertTrue(
                    workerBResult,
                    "Current lock owner must be allowed to finalize"
            );

            // Verify final database state.
            Job finalJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(
                    JobStatus.COMPLETED,
                    finalJob.getStatus()
            );

            JobExecution finalExecutionB =
                    jobExecutionRepository.findById(executionB.getId())
                            .orElseThrow();

            assertEquals(
                    JobStatus.COMPLETED,
                    finalExecutionB.getStatus()
            );

            assertNotNull(finalExecutionB.getFinishedAt());

            // Worker A must still have no successful finalization.
            JobExecution finalExecutionA =
                    jobExecutionRepository.findById(executionA.getId())
                            .orElseThrow();

            assertEquals(
                    JobStatus.RUNNING,
                    finalExecutionA.getStatus()
            );

            assertNull(finalExecutionA.getFinishedAt());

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
}
