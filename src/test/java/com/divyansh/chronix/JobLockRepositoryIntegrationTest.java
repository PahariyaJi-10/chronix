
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

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JobLockRepositoryIntegrationTest {

    @Autowired
    private JobLockRepository jobLockRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void onlyOneWorkerCanAcquireAnActiveLock() {
        Long jobId = uniqueJobId();
        String workerA = worker("A");
        String workerB = worker("B");
        LocalDateTime now = LocalDateTime.now();

        Long tokenA = null;

        try {
            tokenA = acquire(jobId, workerA, now, now.plusMinutes(1));

            assertNotNull(tokenA);

            Long tokenB = acquire(
                    jobId, workerB, now, now.plusMinutes(1));

            assertNull(tokenB);
        } finally {
            release(jobId, workerA, tokenA);
        }
    }

    @Test
    void onlyTheOwnerWithCorrectTokenCanReleaseALock() {
        Long jobId = uniqueJobId();
        String owner = worker("owner");
        String otherWorker = worker("other");
        LocalDateTime now = LocalDateTime.now();

        Long token = null;

        try {
            token = acquire(
                    jobId, owner, now, now.plusMinutes(1));

            assertNotNull(token);

            assertEquals(0,
                    jobLockRepository.releaseLock(
                            jobId, otherWorker, token));

            assertEquals(0,
                    jobLockRepository.releaseLock(
                            jobId, owner, token + 1));

            assertEquals(1,
                    jobLockRepository.releaseLock(
                            jobId, owner, token));

            Long newToken = acquire(
                    jobId,
                    otherWorker,
                    LocalDateTime.now(),
                    LocalDateTime.now().plusMinutes(1)
            );

            assertNotNull(newToken);
            assertTrue(newToken > token);

            // Old owner/token must not release the new owner's lock.
            assertEquals(0,
                    jobLockRepository.releaseLock(
                            jobId, owner, token));

            release(jobId, otherWorker, newToken);
        } finally {
            release(jobId, owner, token);
        }
    }

    @Test
    void anotherWorkerCanAcquireAnExpiredLock() {
        Long jobId = uniqueJobId();
        String workerA = worker("A");
        String workerB = worker("B");
        LocalDateTime now = LocalDateTime.now();

        Long firstToken = null;
        Long secondToken = null;

        try {
            firstToken = acquire(
                    jobId, workerA, now, now.minusSeconds(1));

            assertNotNull(firstToken);

            secondToken = acquire(
                    jobId,
                    workerB,
                    LocalDateTime.now(),
                    LocalDateTime.now().plusMinutes(1)
            );

            assertNotNull(secondToken);
            assertTrue(secondToken > firstToken);
        } finally {
            release(jobId, workerA, firstToken);
            release(jobId, workerB, secondToken);
        }
    }

    @Test
    void simultaneousWorkersCannotBothAcquireTheSameLock()
            throws Exception {

        Long jobId = uniqueJobId();
        String workerA = worker("A");
        String workerB = worker("B");
        LocalDateTime now = LocalDateTime.now();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Long tokenA = null;
        Long tokenB = null;

        try {
            Future<Long> resultA = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Start signal timed out");
                }

                return acquire(
                        jobId, workerA, now, now.plusMinutes(1));
            });

            Future<Long> resultB = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Start signal timed out");
                }

                return acquire(
                        jobId, workerB, now, now.plusMinutes(1));
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));

            start.countDown();

            tokenA = resultA.get(15, TimeUnit.SECONDS);
            tokenB = resultB.get(15, TimeUnit.SECONDS);

            assertTrue(
                    (tokenA != null) ^ (tokenB != null),
                    "Exactly one worker should acquire the lock"
            );

            String winner = tokenA != null ? workerA : workerB;
            String loser = tokenA != null ? workerB : workerA;
            Long winningToken = tokenA != null ? tokenA : tokenB;

            assertEquals(0,
                    jobLockRepository.releaseLock(
                            jobId, loser, winningToken));

            assertEquals(1,
                    jobLockRepository.releaseLock(
                            jobId, winner, winningToken));

            Long retryToken = acquire(
                    jobId,
                    loser,
                    LocalDateTime.now(),
                    LocalDateTime.now().plusMinutes(1)
            );

            assertNotNull(retryToken);
            assertTrue(retryToken > winningToken);

            release(jobId, loser, retryToken);

        } finally {
            start.countDown();
            executor.shutdownNow();

            release(jobId, workerA, tokenA);
            release(jobId, workerB, tokenB);
        }
    }

    @Test
    void onlyOwnerWithCorrectTokenCanRenewALock() {
        Long jobId = uniqueJobId();
        String owner = worker("owner");
        String otherWorker = worker("other");
        LocalDateTime now = LocalDateTime.now();

        Long token = null;

        try {
            token = acquire(
                    jobId, owner, now, now.plusMinutes(1));

            assertNotNull(token);

            assertEquals(0,
                    jobLockRepository.renewLock(
                            jobId, otherWorker, token, 120L));

            assertEquals(0,
                    jobLockRepository.renewLock(
                            jobId, owner, token + 1, 120L));

            assertEquals(1,
                    jobLockRepository.renewLock(
                            jobId, owner, token, 120L));
        } finally {
            release(jobId, owner, token);
        }
    }

    @Test
    void expiredLockCannotBeRenewed() {
        Long jobId = uniqueJobId();
        String owner = worker("owner");
        LocalDateTime now = LocalDateTime.now();

        Long token = null;

        try {
            token = acquire(
                    jobId, owner, now, now.minusSeconds(1));

            assertNotNull(token);

            assertEquals(0,
                    jobLockRepository.renewLock(
                            jobId, owner, token, 120L));
        } finally {
            release(jobId, owner, token);
        }
    }

    @Test
    void renewalExtendsLockExpiration() {
        Long jobId = uniqueJobId();
        String owner = worker("owner");
        LocalDateTime now = LocalDateTime.now();

        Long token = null;

        try {
            token = acquire(
                    jobId, owner, now, now.plusSeconds(10));

            assertNotNull(token);

            Timestamp originalExpiry = jdbcTemplate.queryForObject(
                    "SELECT expires_at FROM job_locks WHERE job_id = ?",
                    Timestamp.class,
                    jobId
            );

            assertNotNull(originalExpiry);

            assertEquals(1,
                    jobLockRepository.renewLock(
                            jobId, owner, token, 120L));

            Timestamp renewedExpiry = jdbcTemplate.queryForObject(
                    "SELECT expires_at FROM job_locks WHERE job_id = ?",
                    Timestamp.class,
                    jobId
            );

            assertNotNull(renewedExpiry);
            assertTrue(renewedExpiry.after(originalExpiry));

            assertTrue(
                    renewedExpiry.toLocalDateTime()
                            .isAfter(LocalDateTime.now().plusSeconds(90))
            );
        } finally {
            release(jobId, owner, token);
        }
    }

    @Test
    void fencingTokenIncreasesWhenExpiredLockIsReacquired() {
        Long jobId = uniqueJobId();
        String workerA = worker("A");
        String workerB = worker("B");
        LocalDateTime now = LocalDateTime.now();

        Long firstToken = null;
        Long secondToken = null;

        try {
            firstToken = acquire(
                    jobId, workerA, now, now.plusMinutes(1));

            assertNotNull(firstToken);

            assertNull(acquire(
                    jobId,
                    workerB,
                    now,
                    now.plusMinutes(1)
            ));

            jdbcTemplate.update(
                    """
                    UPDATE job_locks
                    SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
                    WHERE job_id = ?
                    """,
                    jobId
            );

            secondToken = acquire(
                    jobId,
                    workerB,
                    LocalDateTime.now(),
                    LocalDateTime.now().plusMinutes(1)
            );

            assertNotNull(secondToken);
            assertTrue(secondToken > firstToken);

            // Stale worker A must not renew or release worker B's lock.
            assertEquals(0,
                    jobLockRepository.renewLock(
                            jobId, workerA, firstToken, 120L));

            assertEquals(0,
                    jobLockRepository.releaseLock(
                            jobId, workerA, firstToken));

            // Current owner can still renew and release.
            assertEquals(1,
                    jobLockRepository.renewLock(
                            jobId, workerB, secondToken, 120L));

        } finally {
            release(jobId, workerA, firstToken);
            release(jobId, workerB, secondToken);
        }
    }

    private Long acquire(
            Long jobId,
            String workerId,
            LocalDateTime lockedAt,
            LocalDateTime expiresAt
    ) {
        return jobLockRepository.acquireLockWithToken(
                jobId,
                workerId,
                lockedAt,
                expiresAt
        );
    }

    private void release(Long jobId, String workerId, Long token) {
        if (token != null) {
            jobLockRepository.releaseLock(jobId, workerId, token);
        }
    }

    private String worker(String name) {
        return name + "-" + UUID.randomUUID();
    }

    private Long uniqueJobId() {
        return Math.abs(
                UUID.randomUUID().getMostSignificantBits()
                        % 1_000_000_000L
        ) + 1_000_000_000L;
    }
}
