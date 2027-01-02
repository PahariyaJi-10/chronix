
package com.divyansh.chronix.dto;

import com.divyansh.chronix.entity.JobPriority;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.JobType;
import com.divyansh.chronix.entity.ScheduleType;

import java.time.LocalDateTime;

public class JobResponse {

    private Long id;
    private String name;
    private JobType type;
    private JobStatus status;
    private JobPriority priority;

    private LocalDateTime scheduledAt;
    private String payload;

    private Long dependsOnJobId;
    private ScheduleType scheduleType;
    private String cronExpression;
    private String tags;

    private Integer rateLimit;
    private Integer rateLimitWindowSeconds;
    private Integer maxConcurrentExecutions;

    public JobResponse() {
    }

    public JobResponse(
            Long id,
            String name,
            JobType type,
            JobStatus status,
            JobPriority priority,
            LocalDateTime scheduledAt,
            String payload,
            Long dependsOnJobId,
            ScheduleType scheduleType,
            String cronExpression,
            String tags,
            Integer rateLimit,
            Integer rateLimitWindowSeconds,
            Integer maxConcurrentExecutions
    ) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.status = status;
        this.priority = priority;
        this.scheduledAt = scheduledAt;
        this.payload = payload;
        this.dependsOnJobId = dependsOnJobId;
        this.scheduleType = scheduleType;
        this.cronExpression = cronExpression;
        this.tags = tags;
        this.rateLimit = rateLimit;
        this.rateLimitWindowSeconds = rateLimitWindowSeconds;
        this.maxConcurrentExecutions = maxConcurrentExecutions;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public JobType getType() {
        return type;
    }

    public JobStatus getStatus() {
        return status;
    }

    public JobPriority getPriority() {
        return priority;
    }

    public LocalDateTime getScheduledAt() {
        return scheduledAt;
    }

    public String getPayload() {
        return payload;
    }

    public Long getDependsOnJobId() {
        return dependsOnJobId;
    }

    public ScheduleType getScheduleType() {
        return scheduleType;
    }

    public String getCronExpression() {
        return cronExpression;
    }

    public String getTags() {
        return tags;
    }

    public Integer getRateLimit() {
        return rateLimit;
    }

    public Integer getRateLimitWindowSeconds() {
        return rateLimitWindowSeconds;
    }

    public Integer getMaxConcurrentExecutions() {
        return maxConcurrentExecutions;
    }
}
