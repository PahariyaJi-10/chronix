package com.divyansh.chronix.service;

import com.divyansh.chronix.repository.JobLockRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class JobLockService {

    private final JobLockRepository jobLockRepository;

    @Value("${chronix.job-lock.duration-seconds:60}")
    private long lockDurationSeconds;

    public JobLockService(JobLockRepository jobLockRepository) {
        this.jobLockRepository = jobLockRepository;
    }

    @Transactional
    public JobLockToken acquireLock(
            Long jobId,
            String workerId,
            Integer maxConcurrentExecutions
    ) {

        validateInputs(jobId, workerId);
        validateLockDuration();

        int concurrencyLimit =
                maxConcurrentExecutions == null
                        ? 1
                        : maxConcurrentExecutions;

        if (concurrencyLimit <= 0) {
            throw new IllegalArgumentException(
                    "Maximum concurrent executions must be positive"
            );
        }

        // Serialize lock acquisition for this job across all instances.
        Optional<Long> lockedJob =
                jobLockRepository.lockJobRowForUpdate(jobId);

        if (lockedJob.isEmpty()) {
            return null;
        }

        List<Object[]> acquired =
                jobLockRepository.acquireAvailableSlot(
                        jobId,
                        concurrencyLimit,
                        workerId,
                        lockDurationSeconds
                );

        if (acquired.isEmpty()) {
            return null;
        }

        Object[] result = acquired.get(0);

        Integer slotNumber =
                ((Number) result[0]).intValue();

        Long fencingToken =
                ((Number) result[1]).longValue();

        return new JobLockToken(slotNumber, fencingToken);
    }

    public boolean renewLock(
            Long jobId,
            Integer slotNumber,
            String workerId,
            Long fencingToken
    ) {

        validateInputs(jobId, workerId);
        validateSlot(slotNumber);
        validateToken(fencingToken);
        validateLockDuration();

        return jobLockRepository.renewLock(
                jobId,
                slotNumber,
                workerId,
                fencingToken,
                lockDurationSeconds
        ) > 0;
    }

    public boolean releaseLock(
            Long jobId,
            Integer slotNumber,
            String workerId,
            Long fencingToken
    ) {

        validateInputs(jobId, workerId);
        validateSlot(slotNumber);
        validateToken(fencingToken);

        return jobLockRepository.releaseLock(
                jobId,
                slotNumber,
                workerId,
                fencingToken
        ) > 0;
    }

    private void validateLockDuration() {
        if (lockDurationSeconds <= 0) {
            throw new IllegalStateException(
                    "Job lock duration must be positive"
            );
        }
    }

    private void validateSlot(Integer slotNumber) {
        if (slotNumber == null || slotNumber <= 0) {
            throw new IllegalArgumentException(
                    "Slot number must be positive"
            );
        }
    }

    private void validateToken(Long fencingToken) {
        if (fencingToken == null || fencingToken <= 0) {
            throw new IllegalArgumentException(
                    "Fencing token must be positive"
            );
        }
    }

    private void validateInputs(Long jobId, String workerId) {
        if (jobId == null || jobId <= 0) {
            throw new IllegalArgumentException(
                    "Job ID must be a positive number"
            );
        }

        if (workerId == null || workerId.isBlank()) {
            throw new IllegalArgumentException(
                    "Worker ID must not be blank"
            );
        }
    }
}
