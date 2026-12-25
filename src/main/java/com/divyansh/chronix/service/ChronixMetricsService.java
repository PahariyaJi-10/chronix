
package com.divyansh.chronix.service;

import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.repository.JobRunRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ChronixMetricsService {

    // Existing live metrics
    private final Counter completedJobs;
    private final Counter failedJobs;
    private final Counter retriedJobs;
    private final Timer executionDuration;
    private final AtomicInteger activeJobs = new AtomicInteger(0);

    // Persistent database-backed metrics
    private final AtomicLong persistedCompleted = new AtomicLong(0);
    private final AtomicLong persistedFailed = new AtomicLong(0);
    private final AtomicLong persistedAttempts = new AtomicLong(0);
    private final AtomicLong persistedAdditionalAttempts = new AtomicLong(0);

    private final AtomicReference<Double> persistedAverageDuration =
            new AtomicReference<>(0.0);

    private final AtomicReference<Double> persistedMaximumDuration =
            new AtomicReference<>(0.0);

    private final JobRunRepository jobRunRepository;

    public ChronixMetricsService(
            MeterRegistry registry,
            JobRunRepository jobRunRepository
    ) {
        this.jobRunRepository = jobRunRepository;

        // Existing live counters
        this.completedJobs = Counter.builder("chronix.jobs.completed")
                .description("Live successfully completed job runs")
                .register(registry);

        this.failedJobs = Counter.builder("chronix.jobs.failed")
                .description("Live failed execution attempts")
                .register(registry);

        this.retriedJobs = Counter.builder("chronix.jobs.retried")
                .description("Live execution attempts eligible for retry")
                .register(registry);

        this.executionDuration =
                Timer.builder("chronix.jobs.execution.duration")
                        .description("Live job execution duration")
                        .register(registry);

        Gauge.builder(
                "chronix.jobs.active",
                activeJobs,
                AtomicInteger::get
        )
        .description("Currently active job executions")
        .register(registry);

        // Persistent database-backed gauges
        Gauge.builder(
                "chronix.jobs.persisted.completed",
                persistedCompleted,
                AtomicLong::doubleValue
        )
        .description("Lifetime completed job runs stored in PostgreSQL")
        .register(registry);

        Gauge.builder(
                "chronix.jobs.persisted.failed",
                persistedFailed,
                AtomicLong::doubleValue
        )
        .description("Lifetime failed job runs stored in PostgreSQL")
        .register(registry);

        Gauge.builder(
                "chronix.jobs.persisted.attempts",
                persistedAttempts,
                AtomicLong::doubleValue
        )
        .description("Lifetime execution attempts stored in PostgreSQL")
        .register(registry);

        Gauge.builder(
                "chronix.jobs.persisted.additional.attempts",
                persistedAdditionalAttempts,
                AtomicLong::doubleValue
        )
        .description("Lifetime additional execution attempts")
        .register(registry);

        Gauge.builder(
                "chronix.jobs.persisted.execution.duration.average",
                persistedAverageDuration,
                value -> value.get()
        )
        .description("Lifetime average execution duration in seconds")
        .register(registry);

        Gauge.builder(
                "chronix.jobs.persisted.execution.duration.maximum",
                persistedMaximumDuration,
                value -> value.get()
        )
        .description("Lifetime maximum execution duration in seconds")
        .register(registry);
    }

    // Refresh persistent metrics from PostgreSQL every 15 seconds
    @Scheduled(
            fixedDelayString = "${chronix.metrics.refresh-interval-ms:15000}",
            initialDelay = 0
    )
    public void refreshPersistentMetrics() {

        persistedCompleted.set(
                jobRunRepository.countByStatus(JobRunStatus.COMPLETED)
        );

        persistedFailed.set(
                jobRunRepository.countByStatus(JobRunStatus.FAILED)
        );

        persistedAttempts.set(
                jobRunRepository.getTotalAttempts()
        );

        persistedAdditionalAttempts.set(
                jobRunRepository.getAdditionalAttempts()
        );

        persistedAverageDuration.set(
                jobRunRepository.getAverageExecutionDuration()
        );

        persistedMaximumDuration.set(
                jobRunRepository.getMaximumExecutionDuration()
        );
    }

    public void incrementActiveJobs() {
        activeJobs.incrementAndGet();
    }

    public void decrementActiveJobs() {
        activeJobs.updateAndGet(value -> Math.max(0, value - 1));
    }

    public void recordExecution(
            boolean successful,
            Integer attemptNumber,
            LocalDateTime startedAt,
            LocalDateTime finishedAt
    ) {

        if (successful) {
            completedJobs.increment();
        } else {
            failedJobs.increment();

            if (attemptNumber != null && attemptNumber < 3) {
                retriedJobs.increment();
            }
        }

        if (startedAt != null && finishedAt != null) {

            Duration duration = Duration.between(
                    startedAt,
                    finishedAt
            );

            if (!duration.isNegative()) {
                executionDuration.record(duration);
            }
        }
    }
}
