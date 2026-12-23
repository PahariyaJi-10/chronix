package com.divyansh.chronix.repository;

import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface JobExecutionRepository
        extends JpaRepository<JobExecution, Long> {

    List<JobExecution> findByJobIdOrderByStartedAtDesc(Long jobId);

    List<JobExecution> findAllByOrderByStartedAtDesc();

    long countByStatus(JobStatus status);

    List<JobExecution> findByStatus(JobStatus status);

    long countByJobIdAndStatus(Long jobId, JobStatus status);

    List<JobExecution> findByFinishedAtBefore(LocalDateTime cutoffDate);

    List<JobExecution> findByJobIdAndStartedAtAfter(
            Long jobId,
            LocalDateTime startedAt
    );

    // JobRun-related queries

    List<JobExecution> findByJobRunIdOrderByStartedAtDesc(Long jobRunId);

    long countByJobRunIdAndStatus(Long jobRunId, JobStatus status);

    List<JobExecution> findByJobRunIdAndStatus(
            Long jobRunId,
            JobStatus status
    );
}
