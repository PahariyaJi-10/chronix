
package com.divyansh.chronix.service;

import com.divyansh.chronix.dto.JobRunMetricsResponse;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.repository.JobRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class JobRunMetricsService {

    private final JobRunRepository jobRunRepository;

    public JobRunMetricsService(JobRunRepository jobRunRepository) {
        this.jobRunRepository = jobRunRepository;
    }

    public JobRunMetricsResponse getMetrics() {

        long pendingRuns =
                jobRunRepository.countActiveRunsByStatus(
                        JobRunStatus.PENDING
                );

        long runningRuns =
                jobRunRepository.countActiveRunsByStatus(
                        JobRunStatus.RUNNING
                );

        long completedRuns =
                jobRunRepository.countActiveRunsByStatus(
                        JobRunStatus.COMPLETED
                );

        long failedRuns =
                jobRunRepository.countActiveRunsByStatus(
                        JobRunStatus.FAILED
                );

        long cancelledRuns =
                jobRunRepository.countActiveRunsByStatus(
                        JobRunStatus.CANCELLED
                );

        long totalRuns =
                pendingRuns + runningRuns + completedRuns
                        + failedRuns + cancelledRuns;

        long finishedRuns = completedRuns + failedRuns;

        double successRate = 0.0;
        double failureRate = 0.0;

        if (finishedRuns > 0) {
            successRate = completedRuns * 100.0 / finishedRuns;
            failureRate = failedRuns * 100.0 / finishedRuns;
        }

        return new JobRunMetricsResponse(
                totalRuns,
                pendingRuns,
                runningRuns,
                completedRuns,
                failedRuns,
                cancelledRuns,
                successRate,
                failureRate
        );
    }
}
