package com.divyansh.chronix.dto;

import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobRunTriggerType;

import java.time.LocalDateTime;
import java.util.List;

public class JobRunResponse {

    private Long id;
    private Long jobId;
    private String jobName;
    private JobRunStatus status;
    private JobRunTriggerType triggerType;
    private String occurrenceKey;
    private LocalDateTime scheduledFor;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private Integer attemptCount;
    private String errorMessage;
    private List<JobExecutionResponse> executions;

    public JobRunResponse() {
    }

    public JobRunResponse(
            Long id,
            Long jobId,
            String jobName,
            JobRunStatus status,
            JobRunTriggerType triggerType,
            String occurrenceKey,
            LocalDateTime scheduledFor,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            Integer attemptCount,
            String errorMessage,
            List<JobExecutionResponse> executions
    ) {
        this.id = id;
        this.jobId = jobId;
        this.jobName = jobName;
        this.status = status;
        this.triggerType = triggerType;
        this.occurrenceKey = occurrenceKey;
        this.scheduledFor = scheduledFor;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.attemptCount = attemptCount;
        this.errorMessage = errorMessage;
        this.executions = executions;
    }

    public Long getId() { return id; }
    public Long getJobId() { return jobId; }
    public String getJobName() { return jobName; }
    public JobRunStatus getStatus() { return status; }
    public JobRunTriggerType getTriggerType() { return triggerType; }
    public String getOccurrenceKey() { return occurrenceKey; }
    public LocalDateTime getScheduledFor() { return scheduledFor; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
    public Integer getAttemptCount() { return attemptCount; }
    public String getErrorMessage() { return errorMessage; }
    public List<JobExecutionResponse> getExecutions() { return executions; }
}
