package com.divyansh.chronix;

import com.divyansh.chronix.repository.JobLockRepository;
import com.divyansh.chronix.service.JobLockService;
import com.divyansh.chronix.service.JobLockToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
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
        when(jobLockRepository.lockJobRowForUpdate(23L))
                .thenReturn(Optional.of(23L));

        when(jobLockRepository.acquireAvailableSlot(
                23L, 2, "worker-A", 60L
        )).thenReturn(
                Collections.singletonList(new Object[]{1, 1L})
        );

        JobLockToken token =
                jobLockService.acquireLock(23L, "worker-A", 2);

        assertNotNull(token);
        assertEquals(1, token.slotNumber());
        assertEquals(1L, token.fencingToken());
    }

    @Test
    void nullConcurrencyLimitDefaultsToOne() {
        when(jobLockRepository.lockJobRowForUpdate(23L))
                .thenReturn(Optional.of(23L));

        when(jobLockRepository.acquireAvailableSlot(
                23L, 1, "worker-A", 60L
        )).thenReturn(
                Collections.singletonList(new Object[]{1, 1L})
        );

        JobLockToken token =
                jobLockService.acquireLock(23L, "worker-A", null);

        assertNotNull(token);

        verify(jobLockRepository).acquireAvailableSlot(
                23L, 1, "worker-A", 60L
        );
    }

    @Test
    void workerCannotAcquireWhenNoSlotIsAvailable() {
        when(jobLockRepository.lockJobRowForUpdate(23L))
                .thenReturn(Optional.of(23L));

        when(jobLockRepository.acquireAvailableSlot(
                23L, 1, "worker-B", 60L
        )).thenReturn(List.of());

        assertNull(
                jobLockService.acquireLock(23L, "worker-B", 1)
        );
    }

    @Test
    void nonexistentJobCannotBeLocked() {
        when(jobLockRepository.lockJobRowForUpdate(23L))
                .thenReturn(Optional.empty());

        assertNull(
                jobLockService.acquireLock(23L, "worker-A", 1)
        );

        verify(jobLockRepository, never()).acquireAvailableSlot(
                anyLong(), anyInt(), anyString(), anyLong()
        );
    }

    @Test
    void nonPositiveConcurrencyLimitIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.acquireLock(23L, "worker-A", 0)
        );

        verifyNoInteractions(jobLockRepository);
    }

    @Test
    void ownerCanRenewItsSlot() {
        when(jobLockRepository.renewLock(
                23L, 1, "worker-A", 1L, 60L
        )).thenReturn(1);

        assertTrue(
                jobLockService.renewLock(23L, 1, "worker-A", 1L)
        );
    }

    @Test
    void wrongOwnerCannotRenewSlot() {
        when(jobLockRepository.renewLock(
                23L, 1, "worker-B", 1L, 60L
        )).thenReturn(0);

        assertFalse(
                jobLockService.renewLock(23L, 1, "worker-B", 1L)
        );
    }

    @Test
    void staleFencingTokenCannotRenewSlot() {
        when(jobLockRepository.renewLock(
                23L, 1, "worker-A", 2L, 60L
        )).thenReturn(0);

        assertFalse(
                jobLockService.renewLock(23L, 1, "worker-A", 2L)
        );
    }

    @Test
    void invalidSlotIsRejectedWhenRenewing() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.renewLock(
                        23L, 0, "worker-A", 1L
                )
        );

        verifyNoInteractions(jobLockRepository);
    }

    @Test
    void invalidFencingTokenIsRejectedWhenRenewing() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.renewLock(
                        23L, 1, "worker-A", 0L
                )
        );

        verifyNoInteractions(jobLockRepository);
    }

    @Test
    void ownerCanReleaseItsSlot() {
        when(jobLockRepository.releaseLock(
                23L, 1, "worker-A", 1L
        )).thenReturn(1);

        assertTrue(
                jobLockService.releaseLock(23L, 1, "worker-A", 1L)
        );
    }

    @Test
    void wrongOwnerCannotReleaseSlot() {
        when(jobLockRepository.releaseLock(
                23L, 1, "worker-B", 1L
        )).thenReturn(0);

        assertFalse(
                jobLockService.releaseLock(23L, 1, "worker-B", 1L)
        );
    }

    @Test
    void blankWorkerIdIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> jobLockService.acquireLock(23L, " ", 1)
        );

        verifyNoInteractions(jobLockRepository);
    }
}
