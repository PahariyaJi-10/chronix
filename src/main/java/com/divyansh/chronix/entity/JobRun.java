package com.divyansh.chronix.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "job_runs",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_job_runs_job_occurrence",
                        columnNames = {"job_id", "occurrence_key"}
                )
        }
)
public class JobRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "job_id", nullable = false)
    private Job job;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobRunStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false)
    private JobRunTriggerType triggerType;

    @Column(name = "occurrence_key", nullable = false, length = 100)
    private String occurrenceKey;

    @Column(name = "scheduled_for", nullable = false)
    private LocalDateTime scheduledFor;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    public JobRun() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Job getJob() {
        return job;
    }

    public void setJob(Job job) {
        this.job = job;
    }

    public JobRunStatus getStatus() {
        return status;
    }

    public void setStatus(JobRunStatus status) {
        this.status = status;
    }

    public JobRunTriggerType getTriggerType() {
        return triggerType;
    }

    public void setTriggerType(JobRunTriggerType triggerType) {
        this.triggerType = triggerType;
    }

    public String getOccurrenceKey() {
        return occurrenceKey;
    }

    public void setOccurrenceKey(String occurrenceKey) {
        this.occurrenceKey = occurrenceKey;
    }

    public LocalDateTime getScheduledFor() {
        return scheduledFor;
    }

    public void setScheduledFor(LocalDateTime scheduledFor) {
        this.scheduledFor = scheduledFor;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(LocalDateTime finishedAt) {
        this.finishedAt = finishedAt;
    }

    public Integer getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(Integer attemptCount) {
        this.attemptCount = attemptCount;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
    public String getDispatchOwner() {
    return dispatchOwner;
}

public void setDispatchOwner(String dispatchOwner) {
    this.dispatchOwner = dispatchOwner;
}

public LocalDateTime getDispatchUntil() {
    return dispatchUntil;
}

public void setDispatchUntil(LocalDateTime dispatchUntil) {
    this.dispatchUntil = dispatchUntil;
}
@Column(name = "dispatch_owner")
private String dispatchOwner;

@Column(name = "dispatch_until")
private LocalDateTime dispatchUntil;
    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }
}
