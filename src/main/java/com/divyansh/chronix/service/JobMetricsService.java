package com.divyansh.chronix.service;

import com.divyansh.chronix.dto.JobMetricsResponse;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.repository.JobRepository;
import org.springframework.stereotype.Service;

@Service
public class JobMetricsService {

    private final JobRepository jobRepository;

    public JobMetricsService(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    public JobMetricsResponse getMetrics() {

        long totalJobs =
                jobRepository.countByDeletedAtIsNull();

        long pendingJobs =
                jobRepository.countByDeletedAtIsNullAndStatus(
                        JobStatus.PENDING
                );

        long runningJobs =
                jobRepository.countByDeletedAtIsNullAndStatus(
                        JobStatus.RUNNING
                );

        long completedJobs =
                jobRepository.countByDeletedAtIsNullAndStatus(
                        JobStatus.COMPLETED
                );

        long failedJobs =
                jobRepository.countByDeletedAtIsNullAndStatus(
                        JobStatus.FAILED
                );

        long cancelledJobs =
                jobRepository.countByDeletedAtIsNullAndStatus(
                        JobStatus.CANCELLED
                );

        long pausedJobs =
                jobRepository.countByDeletedAtIsNullAndStatus(
                        JobStatus.PAUSED
                );

        return new JobMetricsResponse(
                totalJobs,
                pendingJobs,
                runningJobs,
                completedJobs,
                failedJobs,
                cancelledJobs,
                pausedJobs
        );
    }
}