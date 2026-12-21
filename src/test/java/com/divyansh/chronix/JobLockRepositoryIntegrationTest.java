
package com.divyansh.chronix;

import com.divyansh.chronix.repository.JobLockRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class JobLockRepositoryIntegrationTest {

    @Autowired
    private JobLockRepository jobLockRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void onlyOneWorkerCanAcquireAnActiveLock() {
        Long jobId = uniqueJobId();
        String workerA = "worker-A-" + UUID.randomUUID();
        String workerB = "worker-B-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, workerA, now, now.plusMinutes(1)));

            assertEquals(0, jobLockRepository.acquireLock(
                    jobId, workerB, now, now.plusMinutes(1)));
        } finally {
            jobLockRepository.releaseLock(jobId, workerA);
            jobLockRepository.releaseLock(jobId, workerB);
        }
    }

    @Test
    void onlyTheOwnerCanReleaseALock() {
        Long jobId = uniqueJobId();
        String owner = "owner-" + UUID.randomUUID();
        String otherWorker = "other-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, owner, now, now.plusMinutes(1)));

            assertEquals(0, jobLockRepository.releaseLock(
                    jobId, otherWorker));

            assertEquals(1, jobLockRepository.releaseLock(
                    jobId, owner));

            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, otherWorker, now, now.plusMinutes(1)));
        } finally {
            jobLockRepository.releaseLock(jobId, owner);
            jobLockRepository.releaseLock(jobId, otherWorker);
        }
    }

    @Test
    void anotherWorkerCanAcquireAnExpiredLock() {
        Long jobId = uniqueJobId();
        String workerA = "worker-A-" + UUID.randomUUID();
        String workerB = "worker-B-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, workerA, now, now.minusSeconds(1)));

            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, workerB, now, now.plusMinutes(1)));
        } finally {
            jobLockRepository.releaseLock(jobId, workerA);
            jobLockRepository.releaseLock(jobId, workerB);
        }
    }

    @Test
    void simultaneousWorkersCannotBothAcquireTheSameLock() throws Exception {
        Long jobId = uniqueJobId();
        String workerA = "worker-A-" + UUID.randomUUID();
        String workerB = "worker-B-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Integer> resultA = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start signal timed out");
                }

                return jobLockRepository.acquireLock(
                        jobId, workerA, now, now.plusMinutes(1));
            });

            Future<Integer> resultB = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start signal timed out");
                }

                return jobLockRepository.acquireLock(
                        jobId, workerB, now, now.plusMinutes(1));
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS),
                    "Both workers should be ready");

            start.countDown();

            int acquiredA = resultA.get(15, TimeUnit.SECONDS);
            int acquiredB = resultB.get(15, TimeUnit.SECONDS);

            assertEquals(1, acquiredA + acquiredB,
                    "Exactly one worker should acquire the lock");

            String winner = acquiredA == 1 ? workerA : workerB;
            String loser = acquiredA == 1 ? workerB : workerA;

            assertEquals(0, jobLockRepository.releaseLock(jobId, loser),
                    "The losing worker must not release the winner's lock");

            assertEquals(1, jobLockRepository.releaseLock(jobId, winner),
                    "The winning worker should be able to release its lock");

            LocalDateTime retryTime = LocalDateTime.now();

            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, loser, retryTime, retryTime.plusMinutes(1)),
                    "The losing worker should acquire the lock after release");

        } finally {
            start.countDown();
            executor.shutdownNow();
            jobLockRepository.releaseLock(jobId, workerA);
            jobLockRepository.releaseLock(jobId, workerB);
        }
    }

    @Test
    void onlyTheOwnerCanRenewALock() {
        Long jobId = uniqueJobId();
        String owner = "owner-" + UUID.randomUUID();
        String otherWorker = "other-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, owner, now, now.plusMinutes(1)));

            assertEquals(0, jobLockRepository.renewLock(
                    jobId, otherWorker, 120));

            assertEquals(1, jobLockRepository.renewLock(
                    jobId, owner, 120));

        } finally {
            jobLockRepository.releaseLock(jobId, owner);
        }
    }

    @Test
    void expiredLockCannotBeRenewed() {
        Long jobId = uniqueJobId();
        String owner = "owner-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, owner, now, now.minusSeconds(1)));

            assertEquals(0, jobLockRepository.renewLock(
                    jobId, owner, 120));

        } finally {
            jobLockRepository.releaseLock(jobId, owner);
        }
    }

    @Test
    void renewalExtendsLockExpiration() {
        Long jobId = uniqueJobId();
        String owner = "owner-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            assertEquals(1, jobLockRepository.acquireLock(
                    jobId, owner, now, now.plusSeconds(10)));

            Timestamp originalExpiry = jdbcTemplate.queryForObject(
                    "SELECT expires_at FROM job_locks WHERE job_id = ?",
                    Timestamp.class,
                    jobId
            );

            assertNotNull(originalExpiry);

            assertEquals(1, jobLockRepository.renewLock(
                    jobId, owner, 120));

            Timestamp renewedExpiry = jdbcTemplate.queryForObject(
                    "SELECT expires_at FROM job_locks WHERE job_id = ?",
                    Timestamp.class,
                    jobId
            );

            assertNotNull(renewedExpiry);

            assertTrue(
                    renewedExpiry.after(originalExpiry),
                    "Renewal should extend the lock expiration"
            );

            assertTrue(
                    renewedExpiry.toLocalDateTime()
                            .isAfter(LocalDateTime.now().plusSeconds(90)),
                    "Renewed lock should remain valid for approximately 120 seconds"
            );

        } finally {
            jobLockRepository.releaseLock(jobId, owner);
        }
    }

    private Long uniqueJobId() {
        return Math.abs(
                UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L
        ) + 1_000_000_000L;
    }
}
