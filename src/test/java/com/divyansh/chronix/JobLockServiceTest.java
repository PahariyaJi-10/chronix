
package com.divyansh.chronix;

import com.divyansh.chronix.repository.JobLockRepository;
import com.divyansh.chronix.service.JobLockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JobLockServiceTest {

    @Mock
    private JobLockRepository jobLockRepository;

    private JobLockService jobLockService;

    @BeforeEach
    void setUp() {
        jobLockService = new JobLockService(jobLockRepository);

        ReflectionTestUtils.setField(
                jobLockService,
                "lockDurationSeconds",
                60L
        );
    }

    @Test
    void workerCanAcquireUnlockedJob() {
        when(jobLockRepository.acquireLockWithToken(
                eq(23L),
                eq("worker-A"),
                any(),
                any()
        )).thenReturn(1L);

        Long token = jobLockService.acquireLock(23L, "worker-A");

        assertNotNull(token);
        assertEquals(1L, token);
    }

    @Test
    void workerCannotAcquireJobWhenAnotherWorkerOwnsLock() {
        when(jobLockRepository.acquireLockWithToken(
                eq(23L),
                eq("worker-B"),
                any(),
                any()
        )).thenReturn(null);

        Long token = jobLockService.acquireLock(23L, "worker-B");

        assertNull(token);
    }

    @Test
    void ownerCanRenewItsLock() {
        when(jobLockRepository.renewLock(
                23L, "worker-A", 1L, 60L
        )).thenReturn(1);

        assertTrue(
                jobLockService.renewLock(23L, "worker-A", 1L)
        );
    }

    @Test
    void workerCannotRenewAnotherWorkersLock() {
        when(jobLockRepository.renewLock(
                23L, "worker-B", 1L, 60L
        )).thenReturn(0);

        assertFalse(
                jobLockService.renewLock(23L, "worker-B", 1L)
        );
    }

    @Test
    void expiredLockCannotBeRenewed() {
        when(jobLockRepository.renewLock(
                23L, "worker-A", 1L, 60L
        )).thenReturn(0);

        assertFalse(
                jobLockService.renewLock(23L, "worker-A", 1L)
        );
    }

    @Test
    void invalidJobIdIsRejectedWhenRenewingLock() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.renewLock(0L, "worker-A", 1L)
        );

        verifyNoInteractions(jobLockRepository);
    }

    @Test
    void invalidFencingTokenIsRejectedWhenRenewingLock() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.renewLock(23L, "worker-A", 0L)
        );

        verifyNoInteractions(jobLockRepository);
    }

    @Test
    void workerCanReleaseItsLock() {
        when(jobLockRepository.releaseLock(
                23L, "worker-A", 1L
        )).thenReturn(1);

        assertTrue(
                jobLockService.releaseLock(23L, "worker-A", 1L)
        );
    }

    @Test
    void workerCannotReleaseAnotherWorkersLock() {
        when(jobLockRepository.releaseLock(
                23L, "worker-B", 1L
        )).thenReturn(0);

        assertFalse(
                jobLockService.releaseLock(23L, "worker-B", 1L)
        );
    }

    @Test
    void invalidJobIdIsRejectedWhenAcquiringLock() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.acquireLock(0L, "worker-A")
        );

        verifyNoInteractions(jobLockRepository);
    }

    @Test
    void blankWorkerIdIsRejectedWhenAcquiringLock() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.acquireLock(23L, " ")
        );

        verifyNoInteractions(jobLockRepository);
    }
}
