package com.divyansh.chronix;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.service.JobExecutionFinalizationService;
import com.divyansh.chronix.service.JobLockService;
import com.divyansh.chronix.service.JobLockToken;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JobExecutionFinalizationIntegrationTest {

    @org.springframework.beans.factory.annotation.Autowired
    private com.divyansh.chronix.repository.WorkspaceRepository workspaceRepository;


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

        job.setWorkspace(getOrCreateLegacyWorkspace());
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
            JobLockToken tokenA =
                    jobLockService.acquireLock(jobId, workerA, 1);

            assertNotNull(tokenA);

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
                            tokenA.slotNumber(),
                            tokenA.fencingToken()
                    )
            );

            jdbcTemplate.update(
                    """
                    UPDATE job_locks
                    SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
                    WHERE job_id = ?
                      AND slot_number = ?
                    """,
                    jobId,
                    tokenA.slotNumber()
            );

            JobLockToken tokenB =
                    jobLockService.acquireLock(jobId, workerB, 1);

            assertNotNull(tokenB);
            assertEquals(tokenA.slotNumber(), tokenB.slotNumber());
            assertTrue(
                    tokenB.fencingToken() > tokenA.fencingToken(),
                    "New worker must receive a higher fencing token"
            );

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
                            tokenB.slotNumber(),
                            tokenB.fencingToken()
                    )
            );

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
                            tokenA.slotNumber(),
                            tokenA.fencingToken()
                    );

            assertFalse(staleWorkerResult);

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

            Job currentJob = jobRepository.findById(jobId)
                    .orElseThrow();

            currentJob.setStatus(JobStatus.COMPLETED);
            executionB.setStatus(JobStatus.COMPLETED);

            boolean workerBResult =
                    finalizationService.finishExecution(
                            currentJob,
                            executionB,
                            workerB,
                            tokenB.slotNumber(),
                            tokenB.fencingToken()
                    );

            assertTrue(workerBResult);

            Job finalJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, finalJob.getStatus());

            JobExecution finalExecutionB =
                    jobExecutionRepository.findById(executionB.getId())
                            .orElseThrow();

            assertEquals(
                    JobStatus.COMPLETED,
                    finalExecutionB.getStatus()
            );

            assertNotNull(finalExecutionB.getFinishedAt());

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
