
package com.divyansh.chronix.service;

import com.divyansh.chronix.dto.CreateJobRequest;
import com.divyansh.chronix.dto.JobResponse;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobAuditAction;
import com.divyansh.chronix.entity.JobPriority;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.JobType;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.exception.JobNotFoundException;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.JobRunRepository;
import com.divyansh.chronix.service.auth.CurrentWorkspaceService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Service
public class JobService {

    private final JobRepository jobRepository;
    private final JobAuditLogService jobAuditLogService;
    private final JobRunRepository jobRunRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final CurrentWorkspaceService currentWorkspaceService;

    public JobService(
            JobRepository jobRepository,
            JobAuditLogService jobAuditLogService,
            JobRunRepository jobRunRepository,
            JobExecutionRepository jobExecutionRepository,
            CurrentWorkspaceService currentWorkspaceService
    ) {
        this.jobRepository = jobRepository;
        this.jobAuditLogService = jobAuditLogService;
        this.jobRunRepository = jobRunRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.currentWorkspaceService = currentWorkspaceService;
    }

    public JobResponse createJob(CreateJobRequest request) {

        validateSchedule(
                request.getScheduleType(),
                request.getCronExpression()
        );

        Job job = new Job();

        // Assign the authenticated user's workspace.
        job.setWorkspace(currentWorkspaceService.getCurrentWorkspace());

        job.setName(request.getName());
        job.setType(request.getType());
        job.setPriority(request.getPriority());
        job.setScheduledAt(request.getScheduledAt());
        job.setPayload(request.getPayload());
        job.setScheduleType(request.getScheduleType());
        job.setCronExpression(request.getCronExpression());
        job.setTags(request.getTags());
        job.setRateLimit(request.getRateLimit());
        job.setRateLimitWindowSeconds(
                request.getRateLimitWindowSeconds()
        );
        job.setMaxConcurrentExecutions(
                request.getMaxConcurrentExecutions()
        );

        if (request.getDependsOnJobId() != null) {

            Job dependencyJob = findJob(request.getDependsOnJobId());

            if (createsCircularDependency(job, dependencyJob)) {
                throw new RuntimeException(
                        "Circular job dependency detected"
                );
            }

            job.setDependsOn(dependencyJob);
        }

        LocalDateTime now = LocalDateTime.now();

        job.setStatus(JobStatus.PENDING);
        job.setRetryCount(0);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);

        Job savedJob = jobRepository.save(job);

        jobAuditLogService.log(
                savedJob,
                JobAuditAction.JOB_CREATED,
                "Job created successfully"
        );

        return toResponse(savedJob);
    }

    public Page<JobResponse> getAllJobs(
            String search,
            String tag,
            JobStatus status,
            JobPriority priority,
            JobType type,
            ScheduleType scheduleType,
            Pageable pageable
    ) {

        String searchTerm =
                search != null && !search.isBlank()
                        ? search.trim()
                        : null;

        String tagTerm =
                tag != null && !tag.isBlank()
                        ? tag.trim()
                        : null;

        Long workspaceId =
                currentWorkspaceService.getCurrentWorkspace().getId();

        Page<Job> jobs = jobRepository.findJobsWithFilters(
                searchTerm,
                tagTerm,
                status,
                priority,
                type,
                scheduleType,
                workspaceId,
                pageable
        );

        return jobs.map(this::toResponse);
    }

    public JobResponse getJobById(Long id) {
        return toResponse(findJob(id));
    }

    public JobResponse updateJob(
            Long id,
            CreateJobRequest request
    ) {

        Job job = findJob(id);

        validateSchedule(
                request.getScheduleType(),
                request.getCronExpression()
        );

        job.setName(request.getName());
        job.setType(request.getType());
        job.setPriority(request.getPriority());
        job.setScheduledAt(request.getScheduledAt());
        job.setPayload(request.getPayload());
        job.setScheduleType(request.getScheduleType());
        job.setCronExpression(request.getCronExpression());
        job.setTags(request.getTags());
        job.setRateLimit(request.getRateLimit());
        job.setRateLimitWindowSeconds(
                request.getRateLimitWindowSeconds()
        );
        job.setMaxConcurrentExecutions(
                request.getMaxConcurrentExecutions()
        );

        if (request.getDependsOnJobId() != null) {

            if (request.getDependsOnJobId().equals(id)) {
                throw new RuntimeException(
                        "A job cannot depend on itself"
                );
            }

            Job dependencyJob = findJob(request.getDependsOnJobId());

            if (createsCircularDependency(job, dependencyJob)) {
                throw new RuntimeException(
                        "Circular job dependency detected"
                );
            }

            job.setDependsOn(dependencyJob);

        } else {
            job.setDependsOn(null);
        }

        job.setUpdatedAt(LocalDateTime.now());

        Job updatedJob = jobRepository.save(job);

        jobAuditLogService.log(
                updatedJob,
                JobAuditAction.JOB_UPDATED,
                "Job updated successfully"
        );

        return toResponse(updatedJob);
    }

    public JobResponse cancelJob(Long id) {

        Job job = findJob(id);

        if (job.getStatus() != JobStatus.PENDING) {
            throw new RuntimeException(
                    "Only PENDING jobs can be cancelled"
            );
        }

        job.setStatus(JobStatus.CANCELLED);
        job.setUpdatedAt(LocalDateTime.now());

        Job cancelledJob = jobRepository.save(job);

        jobAuditLogService.log(
                cancelledJob,
                JobAuditAction.JOB_CANCELLED,
                "Job cancelled successfully"
        );

        return toResponse(cancelledJob);
    }

    public JobResponse pauseJob(Long id) {

        Job job = findJob(id);

        if (job.getStatus() != JobStatus.PENDING) {
            throw new RuntimeException(
                    "Only PENDING jobs can be paused"
            );
        }

        job.setStatus(JobStatus.PAUSED);
        job.setUpdatedAt(LocalDateTime.now());

        Job pausedJob = jobRepository.save(job);

        jobAuditLogService.log(
                pausedJob,
                JobAuditAction.JOB_PAUSED,
                "Job paused successfully"
        );

        return toResponse(pausedJob);
    }

    public JobResponse resumeJob(Long id) {

        Job job = findJob(id);

        if (job.getStatus() != JobStatus.PAUSED) {
            throw new RuntimeException(
                    "Only PAUSED jobs can be resumed"
            );
        }

        job.setStatus(JobStatus.PENDING);
        job.setUpdatedAt(LocalDateTime.now());

        Job resumedJob = jobRepository.save(job);

        jobAuditLogService.log(
                resumedJob,
                JobAuditAction.JOB_RESUMED,
                "Job resumed successfully"
        );

        return toResponse(resumedJob);
    }

    public JobResponse retryJob(Long id) {

        Job job = findJob(id);

        if (job.getStatus() != JobStatus.FAILED) {
            throw new RuntimeException(
                    "Only FAILED jobs can be retried"
            );
        }

        job.setStatus(JobStatus.PENDING);
        job.setRetryCount(0);
        job.setUpdatedAt(LocalDateTime.now());

        Job retriedJob = jobRepository.save(job);

        jobAuditLogService.log(
                retriedJob,
                JobAuditAction.JOB_RETRY_REQUESTED,
                "Manual retry requested"
        );

        return toResponse(retriedJob);
    }

    /**
     * Soft-delete a job while preserving its execution history,
     * audit records, JobRuns, and DLQ records.
     *
     * The Job row is locked before checking active executions.
     * Execution start uses the same lock order.
     */
    @Transactional
    public void deleteJob(Long id) {

        Long workspaceId =
                currentWorkspaceService.getCurrentWorkspace().getId();

        Job job = jobRepository
                .findByIdForUpdateAndWorkspaceId(id, workspaceId)
                .orElseThrow(() ->
                        new JobNotFoundException(
                                "Job not found with id: " + id
                        )
                );

        long runningRuns =
                jobRunRepository.countByJobIdAndStatus(
                        id,
                        JobRunStatus.RUNNING
                );

        long runningExecutions =
                jobExecutionRepository.countByJobIdAndStatus(
                        id,
                        JobStatus.RUNNING
                );

        if (runningRuns > 0 || runningExecutions > 0) {
            throw new IllegalStateException(
                    "Cannot delete a job while it has active executions"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        job.setDeletedAt(now);
        job.setUpdatedAt(now);

        jobRepository.save(job);

        jobAuditLogService.log(
                job,
                JobAuditAction.JOB_DELETED,
                "Job soft-deleted. Historical execution data was preserved."
        );
    }

    private void validateSchedule(
            ScheduleType scheduleType,
            String cronExpression
    ) {

        if (scheduleType == null) {
            throw new RuntimeException("Schedule type is required");
        }

        if (scheduleType == ScheduleType.CRON) {

            if (cronExpression == null || cronExpression.isBlank()) {
                throw new RuntimeException(
                        "Cron expression is required for CRON schedule"
                );
            }

            try {
                org.springframework.scheduling.support.CronExpression
                        .parse(cronExpression);

            } catch (IllegalArgumentException e) {
                throw new RuntimeException(
                        "Invalid cron expression: " + cronExpression
                );
            }
        }

        if (scheduleType != ScheduleType.CRON
                && cronExpression != null
                && !cronExpression.isBlank()) {
            throw new RuntimeException(
                    "Cron expression is only allowed for CRON schedule"
            );
        }
    }

    private boolean createsCircularDependency(
            Job currentJob,
            Job dependencyJob
    ) {

        Set<Long> visitedJobs = new HashSet<>();
        Job current = dependencyJob;

        while (current != null) {

            Long currentId = current.getId();

            if (currentId != null) {

                if (currentId.equals(currentJob.getId())) {
                    return true;
                }

                if (!visitedJobs.add(currentId)) {
                    return true;
                }
            }

            current = current.getDependsOn();
        }

        return false;
    }

    private Job findJob(Long id) {

        Long workspaceId =
                currentWorkspaceService.getCurrentWorkspace().getId();

        return jobRepository
                .findByIdAndWorkspaceIdAndDeletedAtIsNull(
                        id,
                        workspaceId
                )
                .orElseThrow(() ->
                        new JobNotFoundException(
                                "Job not found with id: " + id
                        )
                );
    }

    private JobResponse toResponse(Job job) {

        return new JobResponse(
                job.getId(),
                job.getName(),
                job.getType(),
                job.getStatus(),
                job.getPriority(),
                job.getScheduledAt(),
                job.getPayload(),
                job.getDependsOn() != null
                        ? job.getDependsOn().getId()
                        : null,
                job.getScheduleType(),
                job.getCronExpression(),
                job.getTags(),
                job.getRateLimit(),
                job.getRateLimitWindowSeconds(),
                job.getMaxConcurrentExecutions()
        );
    }
}
