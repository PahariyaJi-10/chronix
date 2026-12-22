package com.divyansh.chronix.recovery;

import com.divyansh.chronix.entity.DeadLetterJob;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobAuditAction;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.repository.DeadLetterJobRepository;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.service.JobAuditLogService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class JobRecoveryService {

    private static final int MAX_RETRIES = 3;
    private static final int RECOVERY_GRACE_SECONDS = 5;

    private final JdbcTemplate jdbcTemplate;
    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final DeadLetterJobRepository deadLetterJobRepository;
    private final JobAuditLogService jobAuditLogService;

    @Value("${chronix.job-lock.duration-seconds:60}")
    private long lockDurationSeconds;

    public JobRecoveryService(
            JdbcTemplate jdbcTemplate,
            JobRepository jobRepository,
            JobExecutionRepository jobExecutionRepository,
            DeadLetterJobRepository deadLetterJobRepository,
            JobAuditLogService jobAuditLogService) {

        this.jdbcTemplate = jdbcTemplate;
        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.deadLetterJobRepository = deadLetterJobRepository;
        this.jobAuditLogService = jobAuditLogService;
    }

    @Scheduled(fixedRate = 10000)
    @Transactional
    public void recoverAbandonedJobs() {

        long recoveryThresholdSeconds =
                lockDurationSeconds + RECOVERY_GRACE_SECONDS;

        /*
         * Atomically recover abandoned jobs.
         *
         * A job is eligible only when:
         * 1. Its status is RUNNING.
         * 2. Its last update is older than the recovery threshold.
         * 3. It has no currently active distributed lock.
         *
         * PostgreSQL UPDATE ... RETURNING ensures that only one
         * Chronix instance can claim a particular recovery.
         */
        String sql = """
                UPDATE jobs j
                SET
                    retry_count = COALESCE(j.retry_count, 0) + 1,
                    status = CASE
                        WHEN COALESCE(j.retry_count, 0) + 1 >= ?
                        THEN 'FAILED'
                        ELSE 'PENDING'
                    END,
                    updated_at = CURRENT_TIMESTAMP
                WHERE j.status = 'RUNNING'
                  AND j.updated_at <=
                      CURRENT_TIMESTAMP - (? * INTERVAL '1 second')
                  AND NOT EXISTS (
                      SELECT 1
                      FROM job_locks l
                      WHERE l.job_id = j.id
                        AND l.expires_at > CURRENT_TIMESTAMP
                  )
                RETURNING j.id, j.retry_count, j.status
                """;

        List<RecoveredJob> recoveredJobs = jdbcTemplate.query(
                sql,
                (resultSet, rowNumber) -> new RecoveredJob(
                        resultSet.getLong("id"),
                        resultSet.getInt("retry_count"),
                        JobStatus.valueOf(resultSet.getString("status"))
                ),
                MAX_RETRIES,
                recoveryThresholdSeconds
        );

        for (RecoveredJob recovered : recoveredJobs) {

            Job job = jobRepository.findById(recovered.jobId())
                    .orElseThrow();

            LocalDateTime recoveredAt = LocalDateTime.now();

            String errorMessage =
                    "Job execution abandoned because its worker stopped "
                            + "renewing the distributed lock.";

            // Close any unfinished execution records.
            jdbcTemplate.update(
                    """
                    UPDATE job_executions
                    SET status = 'FAILED',
                        finished_at = CURRENT_TIMESTAMP,
                        error_message = ?
                    WHERE job_id = ?
                      AND status = 'RUNNING'
                    """,
                    errorMessage,
                    recovered.jobId()
            );

            jobAuditLogService.log(
                    job,
                    JobAuditAction.JOB_FAILED,
                    "Abandoned execution recovered. Attempt: "
                            + recovered.retryCount()
                            + " | Error: "
                            + errorMessage
            );

            if (recovered.status() == JobStatus.FAILED) {

                // Final failed attempt: move the job to the DLQ.
                if (!deadLetterJobRepository.existsByJobId(
                        recovered.jobId())) {

                    DeadLetterJob deadLetterJob =
                            new DeadLetterJob();

                    deadLetterJob.setJob(job);
                    deadLetterJob.setJobName(job.getName());
                    deadLetterJob.setAttemptCount(
                            recovered.retryCount()
                    );
                    deadLetterJob.setErrorMessage(errorMessage);
                    deadLetterJob.setPayload(job.getPayload());
                    deadLetterJob.setFailedAt(recoveredAt);

                    deadLetterJobRepository.save(deadLetterJob);

                    jobAuditLogService.log(
                            job,
                            JobAuditAction.JOB_MOVED_TO_DLQ,
                            "Job moved to Dead-Letter Queue after "
                                    + recovered.retryCount()
                                    + " failed attempts"
                    );
                }

                System.out.println(
                        "Recovered job permanently failed and moved "
                                + "to DLQ: " + job.getName()
                );

            } else {

                System.out.println(
                        "Abandoned job recovered and scheduled for retry: "
                                + job.getName()
                                + " | Attempt: "
                                + recovered.retryCount()
                );
            }
        }
    }

    private record RecoveredJob(
            Long jobId,
            int retryCount,
            JobStatus status
    ) {
    }
}