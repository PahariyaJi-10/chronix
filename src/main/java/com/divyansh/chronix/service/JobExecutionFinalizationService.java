
package com.divyansh.chronix.service;

import com.divyansh.chronix.entity.DeadLetterJob;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobAuditAction;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.repository.DeadLetterJobRepository;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobLockRepository;
import com.divyansh.chronix.repository.JobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class JobExecutionFinalizationService {

    private static final int MAX_RETRIES = 3;

    private final JobLockRepository jobLockRepository;
    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final DeadLetterJobRepository deadLetterJobRepository;
    private final JobAuditLogService jobAuditLogService;

    public JobExecutionFinalizationService(
            JobLockRepository jobLockRepository,
            JobRepository jobRepository,
            JobExecutionRepository jobExecutionRepository,
            DeadLetterJobRepository deadLetterJobRepository,
            JobAuditLogService jobAuditLogService
    ) {
        this.jobLockRepository = jobLockRepository;
        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.deadLetterJobRepository = deadLetterJobRepository;
        this.jobAuditLogService = jobAuditLogService;
    }

    @Transactional
    public boolean startExecution(
            Job job,
            JobExecution execution,
            String lockOwner,
            Integer slotNumber,
            Long fencingToken
    ) {

        if (!ownsValidLock(job, slotNumber, lockOwner, fencingToken)) {
            return false;
        }

        jobExecutionRepository.save(execution);

        jobAuditLogService.log(
                job,
                JobAuditAction.JOB_STARTED,
                "Job execution started. Attempt: "
                        + execution.getAttemptNumber()
        );

        return true;
    }

    @Transactional
    public boolean finishExecution(
            Job job,
            JobExecution execution,
            String lockOwner,
            Integer slotNumber,
            Long fencingToken
    ) {

        // This row lock serializes finalization against lock takeover.
        if (!ownsValidLock(job, slotNumber, lockOwner, fencingToken)) {
            return false;
        }

        LocalDateTime finishedAt = LocalDateTime.now();

        execution.setFinishedAt(finishedAt);
        job.setUpdatedAt(finishedAt);

        if (execution.getStatus() == JobStatus.COMPLETED) {

            jobAuditLogService.log(
                    job,
                    JobAuditAction.JOB_COMPLETED,
                    "Job execution completed successfully"
            );

        } else {

            int retries = job.getRetryCount();

            jobAuditLogService.log(
                    job,
                    JobAuditAction.JOB_FAILED,
                    "Job execution failed. Attempt: "
                            + retries
                            + " | Error: "
                            + execution.getErrorMessage()
            );

            if (retries >= MAX_RETRIES) {

                if (!deadLetterJobRepository.existsByJobId(job.getId())) {

                    DeadLetterJob deadLetterJob = new DeadLetterJob();

                    deadLetterJob.setJob(job);
                    deadLetterJob.setJobName(job.getName());
                    deadLetterJob.setAttemptCount(retries);
                    deadLetterJob.setErrorMessage(
                            execution.getErrorMessage()
                    );
                    deadLetterJob.setPayload(job.getPayload());
                    deadLetterJob.setFailedAt(finishedAt);

                    deadLetterJobRepository.save(deadLetterJob);

                    jobAuditLogService.log(
                            job,
                            JobAuditAction.JOB_MOVED_TO_DLQ,
                            "Job moved to Dead-Letter Queue after "
                                    + retries
                                    + " failed attempts"
                    );
                }
            }
        }

        jobRepository.save(job);
        jobExecutionRepository.save(execution);

        return true;
    }

    private boolean ownsValidLock(
            Job job,
            Integer slotNumber,
            String lockOwner,
            Long fencingToken
    ) {

        return jobLockRepository.findValidLockForUpdate(
                job.getId(),
                slotNumber,
                lockOwner,
                fencingToken
        ).isPresent();
    }
}
