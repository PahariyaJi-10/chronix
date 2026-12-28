package com.divyansh.chronix.service;

import com.divyansh.chronix.entity.DeadLetterJob;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobAuditAction;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.repository.DeadLetterJobRepository;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobLockRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.JobRunRepository;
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
    private final JobRunRepository jobRunRepository;
    private final JobAuditLogService jobAuditLogService;

    public JobExecutionFinalizationService(
            JobLockRepository jobLockRepository,
            JobRepository jobRepository,
            JobExecutionRepository jobExecutionRepository,
            DeadLetterJobRepository deadLetterJobRepository,
            JobRunRepository jobRunRepository,
            JobAuditLogService jobAuditLogService
    ) {
        this.jobLockRepository = jobLockRepository;
        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.deadLetterJobRepository = deadLetterJobRepository;
        this.jobRunRepository = jobRunRepository;
        this.jobAuditLogService = jobAuditLogService;
    }

    // JOB RUN-AWARE EXECUTION START

    @Transactional
    public boolean startExecution(
            Job job,
            JobRun jobRun,
            JobExecution execution,
            String lockOwner,
            Integer slotNumber,
            Long fencingToken
    ) {

        if (job == null || jobRun == null || execution == null
                || job.getId() == null || jobRun.getId() == null) {
            return false;
        }

        // Lock order: Job -> Distributed Lock -> JobRun.
        Job currentJob = jobRepository
                .findByIdForUpdate(job.getId())
                .orElse(null);

        if (currentJob == null || currentJob.getDeletedAt() != null) {
            return false;
        }

        if (!ownsValidLock(
                currentJob,
                slotNumber,
                lockOwner,
                fencingToken
        )) {
            return false;
        }

        JobRun currentRun = jobRunRepository
                .findByIdForUpdate(jobRun.getId())
                .orElse(null);

        if (currentRun == null
                || currentRun.getStatus() != JobRunStatus.PENDING
                || currentRun.getJob() == null
                || !currentRun.getJob().getId().equals(currentJob.getId())) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();

        int currentAttempt = currentRun.getAttemptCount() == null
                ? 0
                : currentRun.getAttemptCount();

        currentRun.setStatus(JobRunStatus.RUNNING);
        currentRun.setStartedAt(now);
        currentRun.setUpdatedAt(now);
        currentRun.setAttemptCount(currentAttempt + 1);
        currentRun.setDispatchOwner(null);
        currentRun.setDispatchUntil(null);

        execution.setJob(currentJob);
        execution.setJobRun(currentRun);
        execution.setSlotNumber(slotNumber);
        execution.setLockOwner(lockOwner);
        execution.setFencingToken(fencingToken);

        currentJob.setStatus(JobStatus.RUNNING);
        currentJob.setUpdatedAt(now);

        jobRunRepository.save(currentRun);
        jobExecutionRepository.save(execution);
        jobRepository.save(currentJob);

        jobAuditLogService.log(
                currentJob,
                JobAuditAction.JOB_STARTED,
                "Job run " + currentRun.getId()
                        + " started. Attempt: "
                        + currentRun.getAttemptCount()
        );

        return true;
    }

    // JOB RUN-AWARE EXECUTION FINALIZATION

    @Transactional
    public boolean finishExecution(
            Job job,
            JobRun jobRun,
            JobExecution execution,
            String lockOwner,
            Integer slotNumber,
            Long fencingToken
    ) {

        if (job == null || jobRun == null || execution == null
                || job.getId() == null || jobRun.getId() == null) {
            return false;
        }

        /*
         * Consistent lock order:
         * 1. Parent Job.
         * 2. Distributed lock.
         * 3. JobRun.
         *
         * Do not reject deleted jobs here. An execution that was
         * already started must still be allowed to finish.
         */
        Job currentJob = jobRepository
                .findByIdForUpdate(job.getId())
                .orElse(null);

        if (currentJob == null) {
            return false;
        }

        if (!ownsValidLock(
                currentJob,
                slotNumber,
                lockOwner,
                fencingToken
        )) {
            return false;
        }

        JobRun currentRun = jobRunRepository
                .findByIdForUpdate(jobRun.getId())
                .orElse(null);

        if (currentRun == null
                || currentRun.getStatus() != JobRunStatus.RUNNING
                || currentRun.getJob() == null
                || !currentRun.getJob().getId().equals(currentJob.getId())) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();

        execution.setJob(currentJob);
        execution.setJobRun(currentRun);
        execution.setFinishedAt(now);

        currentRun.setUpdatedAt(now);
        currentJob.setUpdatedAt(now);

        if (execution.getStatus() == JobStatus.COMPLETED) {

            currentRun.setStatus(JobRunStatus.COMPLETED);
            currentRun.setFinishedAt(now);

            jobAuditLogService.log(
                    currentJob,
                    JobAuditAction.JOB_COMPLETED,
                    "Job run " + currentRun.getId()
                            + " completed successfully."
            );

        } else {

            int currentRetryCount = currentJob.getRetryCount() == null
                    ? 0
                    : currentJob.getRetryCount();

            currentJob.setRetryCount(currentRetryCount + 1);

            String errorMessage = execution.getErrorMessage();

            currentRun.setErrorMessage(errorMessage);

            jobAuditLogService.log(
                    currentJob,
                    JobAuditAction.JOB_FAILED,
                    "Job run " + currentRun.getId()
                            + " failed. Attempt: "
                            + currentRun.getAttemptCount()
                            + " | Error: "
                            + errorMessage
            );

            if (currentRun.getAttemptCount() < MAX_RETRIES) {

                currentRun.setStatus(JobRunStatus.PENDING);
                currentRun.setFinishedAt(null);

            } else {

                currentRun.setStatus(JobRunStatus.FAILED);
                currentRun.setFinishedAt(now);

                DeadLetterJob deadLetterJob = new DeadLetterJob();
                deadLetterJob.setJob(currentJob);
                deadLetterJob.setJobRun(currentRun);
                deadLetterJob.setJobName(currentJob.getName());
                deadLetterJob.setAttemptCount(
                        currentRun.getAttemptCount()
                );
                deadLetterJob.setErrorMessage(errorMessage);
                deadLetterJob.setPayload(currentJob.getPayload());
                deadLetterJob.setFailedAt(now);

                deadLetterJobRepository.save(deadLetterJob);

                jobAuditLogService.log(
                        currentJob,
                        JobAuditAction.JOB_MOVED_TO_DLQ,
                        "Job run " + currentRun.getId()
                                + " moved to Dead-Letter Queue after "
                                + currentRun.getAttemptCount()
                                + " attempts."
                );
            }
        }

        jobRunRepository.save(currentRun);
        jobExecutionRepository.save(execution);

        updateJobAggregateStatus(currentJob);

        jobRepository.save(currentJob);

        return true;
    }

    // UPDATE JOB DEFINITION STATUS

    private void updateJobAggregateStatus(Job job) {

        long runningRuns = jobRunRepository.countByJobIdAndStatus(
                job.getId(),
                JobRunStatus.RUNNING
        );

        long pendingRuns = jobRunRepository.countByJobIdAndStatus(
                job.getId(),
                JobRunStatus.PENDING
        );

        if (runningRuns > 0) {
            job.setStatus(JobStatus.RUNNING);
            return;
        }

        if (pendingRuns > 0) {
            job.setStatus(JobStatus.PENDING);
            return;
        }

        if (job.getScheduleType() == ScheduleType.ONE_TIME) {

            long completedRuns = jobRunRepository.countByJobIdAndStatus(
                    job.getId(),
                    JobRunStatus.COMPLETED
            );

            job.setStatus(
                    completedRuns > 0
                            ? JobStatus.COMPLETED
                            : JobStatus.FAILED
            );

        } else if (job.getStatus() != JobStatus.PAUSED
                && job.getStatus() != JobStatus.CANCELLED) {

            job.setStatus(JobStatus.PENDING);
        }
    }

    // LEGACY EXECUTION START

    @Transactional
    public boolean startExecution(
            Job job,
            JobExecution execution,
            String lockOwner,
            Integer slotNumber,
            Long fencingToken
    ) {

        if (job == null || execution == null || job.getId() == null) {
            return false;
        }

        Job currentJob = jobRepository
                .findByIdForUpdate(job.getId())
                .orElse(null);

        if (currentJob == null || currentJob.getDeletedAt() != null) {
            return false;
        }

        if (!ownsValidLock(
                currentJob,
                slotNumber,
                lockOwner,
                fencingToken
        )) {
            return false;
        }

        execution.setJob(currentJob);
        execution.setSlotNumber(slotNumber);
        execution.setLockOwner(lockOwner);
        execution.setFencingToken(fencingToken);

        jobExecutionRepository.save(execution);

        jobAuditLogService.log(
                currentJob,
                JobAuditAction.JOB_STARTED,
                "Legacy job execution started. Attempt: "
                        + execution.getAttemptNumber()
        );

        return true;
    }

    // LEGACY EXECUTION FINALIZATION


@Transactional
public boolean finishExecution(
        Job job,
        JobExecution execution,
        String lockOwner,
        Integer slotNumber,
        Long fencingToken
) {

    if (job == null || execution == null || job.getId() == null) {
        return false;
    }

    /*
     * Consistent lock order:
     * 1. Parent Job.
     * 2. Distributed Lock.
     *
     * Existing executions may finish after soft deletion.
     */
    Job currentJob = jobRepository
            .findByIdForUpdate(job.getId())
            .orElse(null);

    if (currentJob == null) {
        return false;
    }

    if (!ownsValidLock(
            currentJob,
            slotNumber,
            lockOwner,
            fencingToken
    )) {
        return false;
    }

    LocalDateTime now = LocalDateTime.now();

    execution.setJob(currentJob);
    execution.setFinishedAt(now);
    currentJob.setUpdatedAt(now);

    if (execution.getStatus() == JobStatus.COMPLETED) {

        currentJob.setStatus(JobStatus.COMPLETED);

        jobAuditLogService.log(
                currentJob,
                JobAuditAction.JOB_COMPLETED,
                "Legacy job execution completed successfully."
        );

    } else {

        int retries = currentJob.getRetryCount() == null
                ? 0
                : currentJob.getRetryCount();

        currentJob.setRetryCount(retries + 1);
        currentJob.setStatus(JobStatus.FAILED);

        jobAuditLogService.log(
                currentJob,
                JobAuditAction.JOB_FAILED,
                "Legacy job execution failed. Attempt: "
                        + currentJob.getRetryCount()
                        + " | Error: "
                        + execution.getErrorMessage()
        );

        if (currentJob.getRetryCount() >= MAX_RETRIES
                && !deadLetterJobRepository.existsByJobId(
                        currentJob.getId()
                )) {

            DeadLetterJob deadLetterJob = new DeadLetterJob();

            deadLetterJob.setJob(currentJob);
            deadLetterJob.setJobName(currentJob.getName());
            deadLetterJob.setAttemptCount(
                    currentJob.getRetryCount()
            );
            deadLetterJob.setErrorMessage(
                    execution.getErrorMessage()
            );
            deadLetterJob.setPayload(currentJob.getPayload());
            deadLetterJob.setFailedAt(now);

            deadLetterJobRepository.save(deadLetterJob);

            jobAuditLogService.log(
                    currentJob,
                    JobAuditAction.JOB_MOVED_TO_DLQ,
                    "Legacy job moved to Dead-Letter Queue."
            );
        }
    }

    jobRepository.save(currentJob);
    jobExecutionRepository.save(execution);

    return true;
}

    // FENCING TOKEN VALIDATION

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
