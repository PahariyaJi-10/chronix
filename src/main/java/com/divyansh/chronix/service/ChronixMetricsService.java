package com.divyansh.chronix.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class ChronixMetricsService {

    private final Counter completedJobs;
    private final Counter failedJobs;
    private final Counter retriedJobs;
    private final Timer executionDuration;

    private final AtomicInteger activeJobs = new AtomicInteger(0);

    public ChronixMetricsService(MeterRegistry registry) {

        this.completedJobs = Counter.builder("chronix.jobs.completed")
                .description("Total successfully completed job runs")
                .register(registry);

        this.failedJobs = Counter.builder("chronix.jobs.failed")
                .description("Total failed execution attempts")
                .register(registry);

        this.retriedJobs = Counter.builder("chronix.jobs.retried")
                .description("Total execution attempts eligible for retry")
                .register(registry);

        this.executionDuration =
                Timer.builder("chronix.jobs.execution.duration")
                        .description("Job execution duration")
                        .register(registry);

        Gauge.builder(
                        "chronix.jobs.active",
                        activeJobs,
                        AtomicInteger::get
                )
                .description("Currently active job executions")
                .register(registry);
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