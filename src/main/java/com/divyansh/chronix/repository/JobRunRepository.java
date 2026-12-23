package com.divyansh.chronix.repository;

import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.entity.JobRunStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobRunRepository extends JpaRepository<JobRun, Long> {

    List<JobRun> findByJobIdOrderByCreatedAtDesc(Long jobId);

    List<JobRun> findByStatusOrderByCreatedAtAsc(JobRunStatus status);

    Optional<JobRun> findByJobIdAndOccurrenceKey(
            Long jobId,
            String occurrenceKey
    );

    long countByJobIdAndStatus(
            Long jobId,
            JobRunStatus status
    );
}
