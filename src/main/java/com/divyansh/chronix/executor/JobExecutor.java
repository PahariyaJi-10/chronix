
package com.divyansh.chronix.executor;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobRunTriggerType;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.JobRunRepository;
import com.divyansh.chronix.service.ChronixMetricsService;
import com.divyansh.chronix.service.JobAuditLogService;
import com.divyansh.chronix.service.JobExecutionFinalizationService;
import com.divyansh.chronix.service.JobLockService;
import com.divyansh.chronix.service.JobLockToken;
import com.divyansh.chronix.service.RateLimitService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class JobExecutor {

    private static final long CONCURRENCY_RETRY_DELAY_SECONDS = 10;
    private static final long LOCK_RENEWAL_INTERVAL_SECONDS = 20;

    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobRunRepository jobRunRepository;
    private final JobAuditLogService jobAuditLogService;
    private final RateLimitService rateLimitService;
    private final JobLockService jobLockService;
    private final ScheduledExecutorService lockRenewalExecutor;
    private final ChronixMetricsService chronixMetricsService;

    private JobExecutionFinalizationService finalizationService;

    @Autowired
    public void setFinalizationService(
            JobExecutionFinalizationService finalizationService
    ) {
        this.finalizationService = finalizationService;
    }

    @Value("${chronix.executor.job-timeout-seconds}")
    private long timeoutSeconds;

    private final ExecutorService jobWorkExecutor =
            Executors.newCachedThreadPool();

    private final String workerId =
            "chronix-worker-" + UUID.randomUUID();

    public JobExecutor(
            JobRepository jobRepository,
            JobExecutionRepository jobExecutionRepository,
            JobRunRepository jobRunRepository,
            JobAuditLogService jobAuditLogService,
            RateLimitService rateLimitService,
            JobLockService jobLockService,
            ScheduledExecutorService lockRenewalExecutor,
            ChronixMetricsService chronixMetricsService
    ) {

        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobRunRepository = jobRunRepository;
        this.jobAuditLogService = jobAuditLogService;
        this.rateLimitService = rateLimitService;
        this.jobLockService = jobLockService;
        this.lockRenewalExecutor = lockRenewalExecutor;
        this.chronixMetricsService = chronixMetricsService;
    }

    // ---------------------------------------------------------
    // LEGACY ENTRY POINT
    // ---------------------------------------------------------

    @Async("chronixTaskExecutor")
    public void execute(Job job) {

        if (job == null) {
            return;
        }

        JobRun jobRun = new JobRun();

        LocalDateTime now = LocalDateTime.now();

        jobRun.setJob(job);
        jobRun.setStatus(JobRunStatus.PENDING);
        jobRun.setTriggerType(JobRunTriggerType.MANUAL);
        jobRun.setOccurrenceKey("legacy-" + UUID.randomUUID());
        jobRun.setScheduledFor(now);
        jobRun.setCreatedAt(now);
        jobRun.setUpdatedAt(now);
        jobRun.setAttemptCount(0);

        JobRun savedRun = jobRunRepository.saveAndFlush(jobRun);

        processExecution(job, savedRun);
    }

    // ---------------------------------------------------------
    // JOB RUN ENTRY POINT
    // ---------------------------------------------------------

    @Async("chronixTaskExecutor")
    public void execute(Job job, JobRun jobRun) {

        if (job == null || jobRun == null) {
            return;
        }

        processExecution(job, jobRun);
    }

    // ---------------------------------------------------------
    // MAIN EXECUTION FLOW
    // ---------------------------------------------------------

    private void processExecution(Job job, JobRun jobRun) {

        if (jobRun.getStatus() != JobRunStatus.PENDING) {
            return;
        }

        // Step 1: Rate limit check.

        if (rateLimitService.isRateLimitExceeded(job)) {

            long delaySeconds =
                    job.getRateLimitWindowSeconds() != null
                            ? job.getRateLimitWindowSeconds()
                            : 60;

            deferRun(jobRun, delaySeconds);

            System.out.println(
                    "Rate limit reached for Job: "
                            + job.getName()
                            + " | Run: " + jobRun.getId()
            );

            return;
        }

        // Step 2: Acquire distributed lock.

        String lockOwner = workerId + ":" + UUID.randomUUID();

        JobLockToken lockToken = jobLockService.acquireLock(
                job.getId(),
                lockOwner,
                job.getMaxConcurrentExecutions()
        );

        if (lockToken == null) {

            deferRun(jobRun, CONCURRENCY_RETRY_DELAY_SECONDS);

            System.out.println(
                    "No distributed lock slot available for Job: "
                            + job.getName()
                            + " | Run: " + jobRun.getId()
            );

            return;
        }

        Integer slotNumber = lockToken.slotNumber();
        Long fencingToken = lockToken.fencingToken();

        JobExecution execution = null;
        Future<?> future = null;
        ScheduledFuture<?> renewalTask = null;

        boolean started = false;
        boolean activeMetricTracked = false;

        AtomicBoolean lockLost = new AtomicBoolean(false);

        AtomicReference<Future<?>> activeWorkFuture =
                new AtomicReference<>();

        try {

            // Step 3: Create execution attempt.

            execution = new JobExecution();

            execution.setJob(job);
            execution.setJobRun(jobRun);
            execution.setStatus(JobStatus.RUNNING);
            execution.setStartedAt(LocalDateTime.now());

            execution.setAttemptNumber(
                    (jobRun.getAttemptCount() == null
                            ? 0
                            : jobRun.getAttemptCount()) + 1
            );

            started = finalizationService.startExecution(
                    job,
                    jobRun,
                    execution,
                    lockOwner,
                    slotNumber,
                    fencingToken
            );

            if (!started) {

                lockLost.set(true);

                System.err.println(
                        "Execution rejected. Lock ownership lost "
                                + "or JobRun is no longer pending. Run: "
                                + jobRun.getId()
                );

                return;
            }

            // Track active execution only after successful start.

            chronixMetricsService.incrementActiveJobs();
            activeMetricTracked = true;

            System.out.println(
                    "Executing Job: " + job.getName()
                            + " | Run: " + jobRun.getId()
                            + " | Attempt: "
                            + execution.getAttemptNumber()
                            + " | Worker: " + workerId
                            + " | Slot: " + slotNumber
                            + " | Fencing Token: " + fencingToken
            );

            // Step 4: Lock renewal.

            renewalTask = lockRenewalExecutor.scheduleWithFixedDelay(
                    () -> {

                        if (lockLost.get()) {
                            return;
                        }

                        try {

                            boolean renewed = jobLockService.renewLock(
                                    job.getId(),
                                    slotNumber,
                                    lockOwner,
                                    fencingToken
                            );

                            if (!renewed) {

                                lockLost.set(true);

                                System.err.println(
                                        "Lock renewal failed for Run: "
                                                + jobRun.getId()
                                );

                                Future<?> activeFuture =
                                        activeWorkFuture.get();

                                if (activeFuture != null) {
                                    activeFuture.cancel(true);
                                }
                            }

                        } catch (Exception e) {

                            lockLost.set(true);

                            System.err.println(
                                    "Lock renewal error for Run: "
                                            + jobRun.getId()
                                            + " | " + e.getMessage()
                            );

                            Future<?> activeFuture =
                                    activeWorkFuture.get();

                            if (activeFuture != null) {
                                activeFuture.cancel(true);
                            }
                        }

                    },
                    LOCK_RENEWAL_INTERVAL_SECONDS,
                    LOCK_RENEWAL_INTERVAL_SECONDS,
                    TimeUnit.SECONDS
            );

            // Step 5: Execute actual job work.

            future = jobWorkExecutor.submit(() -> {

                try {

                    String payload = job.getPayload();

                    if (payload != null
                            && payload.equalsIgnoreCase("TIMEOUT")) {

                        Thread.sleep(
                                TimeUnit.SECONDS.toMillis(
                                        timeoutSeconds + 5
                                )
                        );

                    } else {

                        Thread.sleep(5000);
                    }

                    if (payload != null
                            && payload.equalsIgnoreCase("FAIL")) {

                        throw new RuntimeException(
                                "Simulated job failure"
                        );
                    }

                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw new RuntimeException(
                            "Job execution interrupted",
                            e
                    );
                }
            });

            activeWorkFuture.set(future);

            // Step 6: Wait for execution completion.

            try {

                future.get(timeoutSeconds, TimeUnit.SECONDS);

                if (lockLost.get()) {
                    throw new CancellationException(
                            "Distributed lock ownership was lost"
                    );
                }

                execution.setStatus(JobStatus.COMPLETED);

                System.out.println(
                        "Completed Job: " + job.getName()
                                + " | Run: " + jobRun.getId()
                );

            } catch (TimeoutException e) {

                future.cancel(true);

                handleFailure(
                        execution,
                        "Job execution timed out after "
                                + timeoutSeconds + " seconds"
                );

            } catch (CancellationException e) {

                future.cancel(true);

                if (lockLost.get()) {

                    System.err.println(
                            "Execution abandoned because lock was lost. "
                                    + "Run: " + jobRun.getId()
                    );

                } else {

                    handleFailure(
                            execution,
                            "Job execution was cancelled"
                    );
                }

            } catch (ExecutionException e) {

                Throwable cause = e.getCause();

                String errorMessage =
                        cause != null && cause.getMessage() != null
                                ? cause.getMessage()
                                : "Job execution failed";

                handleFailure(execution, errorMessage);

            } catch (InterruptedException e) {

                future.cancel(true);

                Thread.currentThread().interrupt();

                handleFailure(
                        execution,
                        "Job executor thread was interrupted"
                );

            } catch (Exception e) {

                handleFailure(
                        execution,
                        e.getMessage() != null
                                ? e.getMessage()
                                : "Unexpected job execution error"
                );
            }

        } catch (Exception e) {

            if (started && execution != null && !lockLost.get()) {

                handleFailure(
                        execution,
                        e.getMessage() != null
                                ? e.getMessage()
                                : "Unexpected execution error"
                );

            } else {

                System.err.println(
                        "Execution could not be started or continued. "
                                + "Run: " + jobRun.getId()
                                + " | Error: " + e.getMessage()
                );
            }

        } finally {

            // Step 7: Stop lock renewal.

            if (renewalTask != null) {
                renewalTask.cancel(false);
            }

            // Step 8: Finalize execution.

            try {

                if (started && execution != null && !lockLost.get()) {

                    boolean finalized =
                            finalizationService.finishExecution(
                                    job,
                                    jobRun,
                                    execution,
                                    lockOwner,
                                    slotNumber,
                                    fencingToken
                            );

                    if (!finalized) {

                        lockLost.set(true);

                        System.err.println(
                                "Stale worker rejected during finalization. "
                                        + "Run: " + jobRun.getId()
                        );

                    } else {

                        chronixMetricsService.recordExecution(
                                execution.getStatus() == JobStatus.COMPLETED,
                                execution.getAttemptNumber(),
                                execution.getStartedAt(),
                                execution.getFinishedAt()
                        );
                    }
                }

            } catch (Exception e) {

                System.err.println(
                        "Execution finalization failed. Run: "
                                + jobRun.getId()
                                + " | Error: " + e.getMessage()
                );

            } finally {

                // Step 9: Release exact lock token.

                try {

                    boolean released = jobLockService.releaseLock(
                            job.getId(),
                            slotNumber,
                            lockOwner,
                            fencingToken
                    );

                    if (released) {

                        System.out.println(
                                "Distributed lock released. Run: "
                                        + jobRun.getId()
                        );

                    } else {

                        System.err.println(
                                "Lock release skipped or rejected. Run: "
                                        + jobRun.getId()
                        );
                    }

                } catch (Exception e) {

                    System.err.println(
                            "Error releasing lock. Run: "
                                    + jobRun.getId()
                                    + " | Error: " + e.getMessage()
                    );
                }

                // Always decrement active gauge for a tracked execution.

                if (activeMetricTracked) {
                    chronixMetricsService.decrementActiveJobs();
                }
            }
        }
    }

    // ---------------------------------------------------------
    // ATOMICALLY DEFER A PENDING JOB RUN
    // ---------------------------------------------------------

    private void deferRun(
            JobRun jobRun,
            long delaySeconds
    ) {

        LocalDateTime now = LocalDateTime.now();

        int updated = jobRunRepository.deferPendingRun(
                jobRun.getId(),
                JobRunStatus.PENDING,
                now.plusSeconds(delaySeconds),
                now
        );

        if (updated == 0) {

            System.out.println(
                    "Deferral skipped because JobRun is no longer pending. "
                            + "Run: " + jobRun.getId()
            );
        }
    }

    // ---------------------------------------------------------
    // MARK EXECUTION FAILURE
    // ---------------------------------------------------------

    private void handleFailure(
            JobExecution execution,
            String errorMessage
    ) {

        execution.setStatus(JobStatus.FAILED);
        execution.setErrorMessage(errorMessage);

        System.out.println(
                "Execution attempt failed. Attempt: "
                        + execution.getAttemptNumber()
                        + " | Error: " + errorMessage
        );
    }
}
