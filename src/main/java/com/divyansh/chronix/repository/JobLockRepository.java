
package com.divyansh.chronix.repository;

import com.divyansh.chronix.entity.JobLock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

public interface JobLockRepository
        extends JpaRepository<JobLock, Long> {

    @Query(value = """
            WITH acquired AS (
                INSERT INTO job_locks
                    (job_id, locked_by, locked_at, expires_at, fencing_token)
                VALUES
                    (:jobId, :lockedBy, :lockedAt, :expiresAt, 1)
                ON CONFLICT (job_id)
                DO UPDATE SET
                    locked_by = EXCLUDED.locked_by,
                    locked_at = EXCLUDED.locked_at,
                    expires_at = EXCLUDED.expires_at,
                    fencing_token = job_locks.fencing_token + 1
                WHERE job_locks.expires_at <= CURRENT_TIMESTAMP
                RETURNING fencing_token
            )
            SELECT fencing_token FROM acquired
            """, nativeQuery = true)
    Long acquireLockWithToken(
            @Param("jobId") Long jobId,
            @Param("lockedBy") String lockedBy,
            @Param("lockedAt") LocalDateTime lockedAt,
            @Param("expiresAt") LocalDateTime expiresAt
    );

    @Query(value = """
            SELECT *
            FROM job_locks
            WHERE job_id = :jobId
              AND locked_by = :lockedBy
              AND fencing_token = :fencingToken
              AND expires_at > CURRENT_TIMESTAMP
            FOR UPDATE
            """, nativeQuery = true)
    Optional<JobLock> findValidLockForUpdate(
            @Param("jobId") Long jobId,
            @Param("lockedBy") String lockedBy,
            @Param("fencingToken") Long fencingToken
    );

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE job_locks
            SET locked_at = CURRENT_TIMESTAMP,
                expires_at = CURRENT_TIMESTAMP
                    + (:durationSeconds * INTERVAL '1 second')
            WHERE job_id = :jobId
              AND locked_by = :lockedBy
              AND fencing_token = :fencingToken
              AND expires_at > CURRENT_TIMESTAMP
            """, nativeQuery = true)
    int renewLock(
            @Param("jobId") Long jobId,
            @Param("lockedBy") String lockedBy,
            @Param("fencingToken") Long fencingToken,
            @Param("durationSeconds") long durationSeconds
    );

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE job_locks
            SET expires_at = CURRENT_TIMESTAMP
            WHERE job_id = :jobId
              AND locked_by = :lockedBy
              AND fencing_token = :fencingToken
            """, nativeQuery = true)
    int releaseLock(
            @Param("jobId") Long jobId,
            @Param("lockedBy") String lockedBy,
            @Param("fencingToken") Long fencingToken
    );
}
