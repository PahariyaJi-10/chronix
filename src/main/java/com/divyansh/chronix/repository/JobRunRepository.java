
package com.divyansh.chronix.repository;

import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.entity.JobRunStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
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

    // Fetch a JobRun with a database-level write lock.
    // Prevents multiple workers from starting or finalizing
    // the same JobRun using stale entity states.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM JobRun r WHERE r.id = :id")
    Optional<JobRun> findByIdForUpdate(
            @Param("id") Long id
    );

    // Find pending runs that are ready for dispatch.
    @Query("""
            SELECT r
            FROM JobRun r
            WHERE r.status = :status
            AND r.scheduledFor <= :now
            AND (
                r.dispatchUntil IS NULL
                OR r.dispatchUntil <= :now
            )
            ORDER BY r.scheduledFor ASC
            """)
    List<JobRun> findDispatchableRuns(
            @Param("status") JobRunStatus status,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    // Atomically claim a JobRun for dispatch.
    @Modifying
    @Transactional
    @Query("""
            UPDATE JobRun r
            SET r.dispatchOwner = :owner,
                r.dispatchUntil = :leaseUntil,
                r.updatedAt = :now
            WHERE r.id = :id
            AND r.status = :status
            AND r.scheduledFor <= :now
            AND (
                r.dispatchUntil IS NULL
                OR r.dispatchUntil <= :now
            )
            """)
    int claimDispatch(
            @Param("id") Long id,
            @Param("status") JobRunStatus status,
            @Param("owner") String owner,
            @Param("now") LocalDateTime now,
            @Param("leaseUntil") LocalDateTime leaseUntil
    );

    // Atomically defer a run only while it is still PENDING.
    // Prevents a competing worker from changing a RUNNING run.
    @Modifying
    @Transactional
    @Query("""
            UPDATE JobRun r
            SET r.scheduledFor = :scheduledFor,
                r.updatedAt = :now,
                r.dispatchOwner = NULL,
                r.dispatchUntil = NULL
            WHERE r.id = :id
            AND r.status = :status
            """)
    int deferPendingRun(
            @Param("id") Long id,
            @Param("status") JobRunStatus status,
            @Param("scheduledFor") LocalDateTime scheduledFor,
            @Param("now") LocalDateTime now
    );

long countByStatus(JobRunStatus status);

@Query("SELECT COALESCE(SUM(r.attemptCount), 0) FROM JobRun r")
Long getTotalAttempts();

@Query("SELECT COALESCE(SUM(r.attemptCount - 1), 0) FROM JobRun r")
Long getAdditionalAttempts();

@Query(value = """
        SELECT COALESCE(
            AVG(EXTRACT(EPOCH FROM (finished_at - started_at))),
            0
        )
        FROM job_runs
        WHERE started_at IS NOT NULL
        AND finished_at IS NOT NULL
        """, nativeQuery = true)
Double getAverageExecutionDuration();

@Query(value = """
        SELECT COALESCE(
            MAX(EXTRACT(EPOCH FROM (finished_at - started_at))),
            0
        )
        FROM job_runs
        WHERE started_at IS NOT NULL
        AND finished_at IS NOT NULL
        """, nativeQuery = true)
Double getMaximumExecutionDuration();}
