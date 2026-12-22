
package com.divyansh.chronix.service;

import com.divyansh.chronix.repository.JobLockRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class JobLockService {

    private final JobLockRepository jobLockRepository;

    @Value("${chronix.job-lock.duration-seconds:60}")
    private long lockDurationSeconds;

    public JobLockService(JobLockRepository jobLockRepository) {
        this.jobLockRepository = jobLockRepository;
    }

    public Long acquireLock(Long jobId, String workerId) {

        validateInputs(jobId, workerId);
        validateLockDuration();

        LocalDateTime now = LocalDateTime.now();

        return jobLockRepository.acquireLockWithToken(
                jobId,
                workerId,
                now,
                now.plusSeconds(lockDurationSeconds)
        );
    }

    public boolean renewLock(
            Long jobId,
            String workerId,
            Long fencingToken
    ) {

        validateInputs(jobId, workerId);
        validateToken(fencingToken);
        validateLockDuration();

        return jobLockRepository.renewLock(
                jobId,
                workerId,
                fencingToken,
                lockDurationSeconds
        ) > 0;
    }

    public boolean releaseLock(
            Long jobId,
            String workerId,
            Long fencingToken
    ) {

        validateInputs(jobId, workerId);
        validateToken(fencingToken);

        return jobLockRepository.releaseLock(
                jobId,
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
