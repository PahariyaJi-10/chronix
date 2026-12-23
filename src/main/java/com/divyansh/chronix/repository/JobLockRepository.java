package com.divyansh.chronix.repository;

import com.divyansh.chronix.entity.JobLock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface JobLockRepository extends JpaRepository<JobLock, Long> {

    @Query(
            value = """
                    SELECT id
                    FROM jobs
                    WHERE id = :jobId
                    FOR UPDATE
                    """,
            nativeQuery = true
    )
    Optional<Long> lockJobRowForUpdate(
            @Param("jobId") Long jobId
    );

    @Query(
            value = """
                    WITH candidate AS (
                        SELECT slots.slot_number
                        FROM generate_series(
                            1,
                            :maxConcurrentExecutions
                        ) AS slots(slot_number)
                        WHERE NOT EXISTS (
                            SELECT 1
                            FROM job_locks jl
                            WHERE jl.job_id = :jobId
                              AND jl.slot_number = slots.slot_number
                              AND jl.expires_at > CURRENT_TIMESTAMP
                        )
                        ORDER BY slots.slot_number
                        LIMIT 1
                    ),
                    acquired AS (
                        INSERT INTO job_locks (
                            job_id,
                            slot_number,
                            locked_by,
                            locked_at,
                            expires_at,
                            fencing_token
                        )
                        SELECT
                            :jobId,
                            candidate.slot_number,
                            :lockedBy,
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                                + (:durationSeconds * INTERVAL '1 second'),
                            1
                        FROM candidate
                        ON CONFLICT (job_id, slot_number)
                        DO UPDATE SET
                            locked_by = EXCLUDED.locked_by,
                            locked_at = CURRENT_TIMESTAMP,
                            expires_at = EXCLUDED.expires_at,
                            fencing_token = job_locks.fencing_token + 1
                        WHERE job_locks.expires_at <= CURRENT_TIMESTAMP
                        RETURNING slot_number, fencing_token
                    )
                    SELECT slot_number, fencing_token
                    FROM acquired
                    """,
            nativeQuery = true
    )
    List<Object[]> acquireAvailableSlot(
            @Param("jobId") Long jobId,
            @Param("maxConcurrentExecutions") Integer maxConcurrentExecutions,
            @Param("lockedBy") String lockedBy,
            @Param("durationSeconds") long durationSeconds
    );

    @Query(
            value = """
                    SELECT *
                    FROM job_locks
                    WHERE job_id = :jobId
                      AND slot_number = :slotNumber
                      AND locked_by = :lockedBy
                      AND fencing_token = :fencingToken
                      AND expires_at > CURRENT_TIMESTAMP
                    FOR UPDATE
                    """,
            nativeQuery = true
    )
    Optional<JobLock> findValidLockForUpdate(
            @Param("jobId") Long jobId,
            @Param("slotNumber") Integer slotNumber,
            @Param("lockedBy") String lockedBy,
            @Param("fencingToken") Long fencingToken
    );

    @Modifying
    @Transactional
    @Query(
            value = """
                    UPDATE job_locks
                    SET locked_at = CURRENT_TIMESTAMP,
                        expires_at = CURRENT_TIMESTAMP
                            + (:durationSeconds * INTERVAL '1 second')
                    WHERE job_id = :jobId
                      AND slot_number = :slotNumber
                      AND locked_by = :lockedBy
                      AND fencing_token = :fencingToken
                      AND expires_at > CURRENT_TIMESTAMP
                    """,
            nativeQuery = true
    )
    int renewLock(
            @Param("jobId") Long jobId,
            @Param("slotNumber") Integer slotNumber,
            @Param("lockedBy") String lockedBy,
            @Param("fencingToken") Long fencingToken,
            @Param("durationSeconds") long durationSeconds
    );

    @Modifying
    @Transactional
    @Query(
            value = """
                    UPDATE job_locks
                    SET expires_at = CURRENT_TIMESTAMP
                    WHERE job_id = :jobId
                      AND slot_number = :slotNumber
                      AND locked_by = :lockedBy
                      AND fencing_token = :fencingToken
                    """,
            nativeQuery = true
    )
    int releaseLock(
            @Param("jobId") Long jobId,
            @Param("slotNumber") Integer slotNumber,
            @Param("lockedBy") String lockedBy,
            @Param("fencingToken") Long fencingToken
    );
}
