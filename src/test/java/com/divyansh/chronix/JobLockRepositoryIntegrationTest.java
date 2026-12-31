package com.divyansh.chronix;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.service.JobLockService;
import com.divyansh.chronix.service.JobLockToken;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JobLockRepositoryIntegrationTest {

    @org.springframework.beans.factory.annotation.Autowired
    private com.divyansh.chronix.repository.WorkspaceRepository workspaceRepository;


    @Autowired
    private JobLockService jobLockService;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void onlyOneWorkerCanAcquireSingleConcurrencySlot() {
        Job job = createJob();
        String workerA = worker("A");
        String workerB = worker("B");

        try {
            JobLockToken tokenA =
                    jobLockService.acquireLock(job.getId(), workerA, 1);

            assertNotNull(tokenA);
            assertEquals(1, tokenA.slotNumber());

            JobLockToken tokenB =
                    jobLockService.acquireLock(job.getId(), workerB, 1);

            assertNull(tokenB);
        } finally {
            cleanup(job.getId());
        }
    }

    @Test
    void twoWorkersCanAcquireTwoDifferentSlots() {
        Job job = createJob();
        String workerA = worker("A");
        String workerB = worker("B");
        String workerC = worker("C");

        try {
            JobLockToken tokenA =
                    jobLockService.acquireLock(job.getId(), workerA, 2);

            JobLockToken tokenB =
                    jobLockService.acquireLock(job.getId(), workerB, 2);

            JobLockToken tokenC =
                    jobLockService.acquireLock(job.getId(), workerC, 2);

            assertNotNull(tokenA);
            assertNotNull(tokenB);
            assertNull(tokenC);

            assertNotEquals(
                    tokenA.slotNumber(),
                    tokenB.slotNumber()
            );

            assertEquals(2, getActiveLockCount(job.getId()));
        } finally {
            cleanup(job.getId());
        }
    }

    @Test
    void expiredSlotCanBeReacquiredWithHigherFencingToken() {
        Job job = createJob();
        String workerA = worker("A");
        String workerB = worker("B");

        try {
            JobLockToken first =
                    jobLockService.acquireLock(job.getId(), workerA, 1);

            assertNotNull(first);

            jdbcTemplate.update(
                    """
                    UPDATE job_locks
                    SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
                    WHERE job_id = ?
                      AND slot_number = ?
                    """,
                    job.getId(),
                    first.slotNumber()
            );

            JobLockToken second =
                    jobLockService.acquireLock(job.getId(), workerB, 1);

            assertNotNull(second);
            assertEquals(first.slotNumber(), second.slotNumber());
            assertTrue(second.fencingToken() > first.fencingToken());

            assertFalse(
                    jobLockService.renewLock(
                            job.getId(),
                            first.slotNumber(),
                            workerA,
                            first.fencingToken()
                    ),
                    "Old owner must not renew a reclaimed slot"
            );

            assertFalse(
                    jobLockService.releaseLock(
                            job.getId(),
                            first.slotNumber(),
                            workerA,
                            first.fencingToken()
                    ),
                    "Old owner must not release a reclaimed slot"
            );

            assertTrue(
                    jobLockService.releaseLock(
                            job.getId(),
                            second.slotNumber(),
                            workerB,
                            second.fencingToken()
                    )
            );
        } finally {
            cleanup(job.getId());
        }
    }

    @Test
    void onlyCorrectOwnerAndTokenCanRenewAndReleaseSlot() {
        Job job = createJob();
        String owner = worker("owner");
        String otherWorker = worker("other");

        try {
            JobLockToken token =
                    jobLockService.acquireLock(job.getId(), owner, 1);

            assertNotNull(token);

            assertFalse(
                    jobLockService.renewLock(
                            job.getId(),
                            token.slotNumber(),
                            otherWorker,
                            token.fencingToken()
                    )
            );

            assertFalse(
                    jobLockService.renewLock(
                            job.getId(),
                            token.slotNumber(),
                            owner,
                            token.fencingToken() + 1
                    )
            );

            assertTrue(
                    jobLockService.renewLock(
                            job.getId(),
                            token.slotNumber(),
                            owner,
                            token.fencingToken()
                    )
            );

            assertFalse(
                    jobLockService.releaseLock(
                            job.getId(),
                            token.slotNumber(),
                            otherWorker,
                            token.fencingToken()
                    )
            );

            assertFalse(
                    jobLockService.releaseLock(
                            job.getId(),
                            token.slotNumber(),
                            owner,
                            token.fencingToken() + 1
                    )
            );

            assertTrue(
                    jobLockService.releaseLock(
                            job.getId(),
                            token.slotNumber(),
                            owner,
                            token.fencingToken()
                    )
            );
        } finally {
            cleanup(job.getId());
        }
    }

    @Test
    void simultaneousWorkersCannotExceedSingleSlotLimit()
            throws Exception {

        Job job = createJob();
        String workerA = worker("A");
        String workerB = worker("B");

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<JobLockToken> resultA = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start signal timed out");
                }

                return jobLockService.acquireLock(
                        job.getId(), workerA, 1
                );
            });

            Future<JobLockToken> resultB = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start signal timed out");
                }

                return jobLockService.acquireLock(
                        job.getId(), workerB, 1
                );
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            JobLockToken tokenA = resultA.get(20, TimeUnit.SECONDS);
            JobLockToken tokenB = resultB.get(20, TimeUnit.SECONDS);

            assertTrue(
                    (tokenA != null) ^ (tokenB != null),
                    "Exactly one worker should acquire the only slot"
            );

            assertEquals(1, getActiveLockCount(job.getId()));

        } finally {
            start.countDown();
            executor.shutdownNow();
            cleanup(job.getId());
        }
    }

    private Job createJob() {
        LocalDateTime now = LocalDateTime.now();

        Job job = new Job();

        job.setWorkspace(getOrCreateLegacyWorkspace());
        job.setName("Lock Integration Test " + UUID.randomUUID());
        job.setStatus(JobStatus.PENDING);
        job.setScheduleType(ScheduleType.ONE_TIME);
        job.setScheduledAt(now.plusDays(1));
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        job.setRetryCount(0);
        job.setPayload("LOCK_TEST");

        return jobRepository.saveAndFlush(job);
    }

    private int getActiveLockCount(Long jobId) {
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

    private String worker(String name) {
        return name + "-" + UUID.randomUUID();
    }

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
