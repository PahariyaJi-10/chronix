package com.divyansh.chronix.service;

import com.divyansh.chronix.dto.JobExecutionResponse;
import com.divyansh.chronix.dto.JobRunResponse;
import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.exception.JobNotFoundException;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.JobRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class JobRunService {

    private final JobRunRepository jobRunRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobRepository jobRepository;

    public JobRunService(
            JobRunRepository jobRunRepository,
            JobExecutionRepository jobExecutionRepository,
            JobRepository jobRepository
    ) {
        this.jobRunRepository = jobRunRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobRepository = jobRepository;
    }

    public List<JobRunResponse> getAllRuns() {

        return jobRunRepository.findAll()
                .stream()
                .filter(this::belongsToActiveJob)
                .sorted(Comparator.comparing(
                        JobRun::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .map(run -> mapToResponse(run, false))
                .toList();
    }

    public List<JobRunResponse> getRunsByJobId(Long jobId) {

        findActiveJob(jobId);

        return jobRunRepository
                .findByJobIdOrderByCreatedAtDesc(jobId)
                .stream()
                .map(run -> mapToResponse(run, false))
                .toList();
    }

    public JobRunResponse getRunById(Long runId) {

        JobRun run = jobRunRepository.findById(runId)
                .orElseThrow(() ->
                        new JobNotFoundException(
                                "Job run not found with id: " + runId
                        )
                );

        if (!belongsToActiveJob(run)) {
            throw new JobNotFoundException(
                    "Job run not found with id: " + runId
            );
        }

        return mapToResponse(run, true);
    }

    private JobRunResponse mapToResponse(
            JobRun run,
            boolean includeExecutions
    ) {

        List<JobExecutionResponse> executions = List.of();

        if (includeExecutions) {

            executions = jobExecutionRepository
                    .findByJobRunIdOrderByStartedAtDesc(run.getId())
                    .stream()
                    .sorted(Comparator.comparing(
                            JobExecution::getStartedAt,
                            Comparator.nullsLast(Comparator.naturalOrder())
                    ))
                    .map(this::mapExecution)
                    .toList();
        }

        Job job = run.getJob();

        return new JobRunResponse(
                run.getId(),
                job.getId(),
                job.getName(),
                run.getStatus(),
                run.getTriggerType(),
                run.getOccurrenceKey(),
                run.getScheduledFor(),
                run.getCreatedAt(),
                run.getUpdatedAt(),
                run.getStartedAt(),
                run.getFinishedAt(),
                run.getAttemptCount(),
                run.getErrorMessage(),
                executions
        );
    }

    private JobExecutionResponse mapExecution(JobExecution execution) {

        return new JobExecutionResponse(
                execution.getId(),
                execution.getJob().getId(),
                execution.getStatus(),
                execution.getStartedAt(),
                execution.getFinishedAt(),
                execution.getAttemptNumber(),
                execution.getErrorMessage()
        );
    }

    private boolean belongsToActiveJob(JobRun run) {
        return run.getJob() != null
                && run.getJob().getDeletedAt() == null;
    }

    private Job findActiveJob(Long jobId) {

        Job job = jobRepository.findById(jobId)
                .orElseThrow(() ->
                        new JobNotFoundException(
                                "Job not found with id: " + jobId
                        )
                );

        if (job.getDeletedAt() != null) {
            throw new JobNotFoundException(
                    "Job not found with id: " + jobId
            );
        }

        return job;
    }
}
