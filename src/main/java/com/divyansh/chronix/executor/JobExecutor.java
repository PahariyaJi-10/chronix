
package com.divyansh.chronix.executor;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.repository.DeadLetterJobRepository;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.service.JobAuditLogService;
import com.divyansh.chronix.service.JobExecutionFinalizationService;
import com.divyansh.chronix.service.JobLockService;
import com.divyansh.chronix.service.RateLimitService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.support.CronExpression;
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

    private static final int MAX_RETRIES = 3;

    private static final long CONCURRENCY_RETRY_DELAY_SECONDS = 10;

    private static final long LOCK_RENEWAL_INTERVAL_SECONDS = 20;

    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobAuditLogService jobAuditLogService;
    private final RateLimitService rateLimitService;
    private final JobLockService jobLockService;
    private final ScheduledExecutorService lockRenewalExecutor;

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
            DeadLetterJobRepository deadLetterJobRepository,
            JobAuditLogService jobAuditLogService,
            RateLimitService rateLimitService,
            JobLockService jobLockService,
            ScheduledExecutorService lockRenewalExecutor
    ) {

        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobAuditLogService = jobAuditLogService;
        this.rateLimitService = rateLimitService;
        this.jobLockService = jobLockService;
        this.lockRenewalExecutor = lockRenewalExecutor;
    }

    @Async("chronixTaskExecutor")
    public void execute(Job job) {

        // Step 1: Enforce per-job concurrency limit.
        Integer maxConcurrent = job.getMaxConcurrentExecutions();

        if (maxConcurrent != null) {

            long runningExecutions =
                    jobExecutionRepository.countByJobIdAndStatus(
                            job.getId(),
                            JobStatus.RUNNING
                    );

            if (runningExecutions >= maxConcurrent) {

                rescheduleJob(job, CONCURRENCY_RETRY_DELAY_SECONDS);

                System.out.println(
                        "Concurrency limit reached for Job: "
                                + job.getName()
                                + " | Running: " + runningExecutions
                                + " | Maximum: " + maxConcurrent
                );

                return;
            }
        }

        // Step 2: Enforce rate limit.
        if (rateLimitService.isRateLimitExceeded(job)) {

            long delaySeconds =
                    job.getRateLimitWindowSeconds() != null
                            ? job.getRateLimitWindowSeconds()
                            : 60;

            rescheduleJob(job, delaySeconds);

            System.out.println(
                    "Rate limit reached for Job: "
                            + job.getName()
            );

            return;
        }

        // Step 3: Acquire distributed lock and fencing token.
        String lockOwner =
                workerId + ":" + UUID.randomUUID();

        Long fencingToken = jobLockService.acquireLock(
                job.getId(),
                lockOwner
        );

        if (fencingToken == null) {

            rescheduleJob(
                    job,
                    CONCURRENCY_RETRY_DELAY_SECONDS
            );

            System.out.println(
                    "Distributed lock unavailable for Job: "
                            + job.getName()
                            + " | Worker: " + workerId
            );

            return;
        }

        JobExecution execution = null;

        Future<?> future = null;

        ScheduledFuture<?> renewalTask = null;

        AtomicBoolean lockLost = new AtomicBoolean(false);

        AtomicReference<Future<?>> activeWorkFuture =
                new AtomicReference<>();

        try {

            // Step 4: Create execution record.
            execution = new JobExecution();

            execution.setJob(job);
            execution.setStatus(JobStatus.RUNNING);
            execution.setStartedAt(LocalDateTime.now());
            execution.setAttemptNumber(job.getRetryCount() + 1);

            // Initial execution save must also validate ownership.
            boolean started = finalizationService.startExecution(
                    job,
                    execution,
                    lockOwner,
                    fencingToken
            );

            if (!started) {

                lockLost.set(true);

                System.err.println(
                        "Execution rejected because lock ownership "
                                + "was lost. Job: " + job.getName()
                );

                return;
            }

            System.out.println(
                    "Executing Job: " + job.getName()
                            + " | Attempt: "
                            + execution.getAttemptNumber()
                            + " | Worker: " + workerId
                            + " | Fencing Token: " + fencingToken
            );

            // Step 5: Automatically renew lock.
            renewalTask = lockRenewalExecutor.scheduleWithFixedDelay(
                    () -> {

                        if (lockLost.get()) {
                            return;
                        }

                        try {

                            boolean renewed =
                                    jobLockService.renewLock(
                                            job.getId(),
                                            lockOwner,
                                            fencingToken
                                    );

                            if (!renewed) {

                                lockLost.set(true);

                                System.err.println(
                                        "Lock renewal failed for Job: "
                                                + job.getName()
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
                                    "Lock renewal error for Job: "
                                            + job.getName()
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

            // Step 6: Submit actual job work.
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

            // Step 7: Wait for completion.
            try {

                future.get(
                        timeoutSeconds,
                        TimeUnit.SECONDS
                );

                if (lockLost.get()) {
                    throw new CancellationException(
                            "Distributed lock ownership was lost"
                    );
                }

                execution.setStatus(JobStatus.COMPLETED);

                scheduleNextExecution(job);

                System.out.println(
                        "Completed Job: " + job.getName()
                );

            } catch (TimeoutException e) {

                future.cancel(true);

                handleFailure(
                        job,
                        execution,
                        "Job execution timed out after "
                                + timeoutSeconds + " seconds"
                );

            } catch (CancellationException e) {

                future.cancel(true);

                if (lockLost.get()) {

                    System.err.println(
                            "Execution abandoned because lock was lost: "
                                    + job.getName()
                    );

                } else {

                    handleFailure(
                            job,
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

                handleFailure(
                        job,
                        execution,
                        errorMessage
                );

            } catch (InterruptedException e) {

                future.cancel(true);

                Thread.currentThread().interrupt();

                handleFailure(
                        job,
                        execution,
                        "Job executor thread was interrupted"
                );

            } catch (Exception e) {

                handleFailure(
                        job,
                        execution,
                        e.getMessage() != null
                                ? e.getMessage()
                                : "Unexpected job execution error"
                );
            }

        } catch (Exception e) {

            if (execution != null && !lockLost.get()) {

                handleFailure(
                        job,
                        execution,
                        e.getMessage() != null
                                ? e.getMessage()
                                : "Unexpected execution error"
                );

            } else {

                System.err.println(
                        "Execution could not be started or continued: "
                                + e.getMessage()
                );
            }

        } finally {

            // Step 8: Stop lock renewal.
            if (renewalTask != null) {
                renewalTask.cancel(false);
            }

            // Step 9: Finalize only if ownership is still valid.
            try {

                if (execution != null && !lockLost.get()) {

                    boolean finalized =
                            finalizationService.finishExecution(
                                    job,
                                    execution,
                                    lockOwner,
                                    fencingToken
                            );

                    if (!finalized) {

                        lockLost.set(true);

                        System.err.println(
                                "Stale worker rejected during finalization. "
                                        + "Job: " + job.getName()
                        );
                    }
                }

            } catch (Exception e) {

                System.err.println(
                        "Execution finalization failed for Job: "
                                + job.getName()
                                + " | Error: " + e.getMessage()
                );

            } finally {

                // Release only this exact fencing-token lock.
                try {

                    boolean released =
                            jobLockService.releaseLock(
                                    job.getId(),
                                    lockOwner,
                                    fencingToken
                            );

                    if (released) {

                        System.out.println(
                                "Distributed lock released for Job: "
                                        + job.getName()
                        );

                    } else {

                        System.err.println(
                                "Lock release skipped or rejected for Job: "
                                        + job.getName()
                        );
                    }

                } catch (Exception e) {

                    System.err.println(
                            "Error releasing lock for Job: "
                                    + job.getName()
                                    + " | " + e.getMessage()
                    );
                }
            }
        }
    }

    private void rescheduleJob(
            Job job,
            long delaySeconds
    ) {

        LocalDateTime nextAttempt =
                LocalDateTime.now().plusSeconds(delaySeconds);

        job.setScheduledAt(nextAttempt);
        job.setStatus(JobStatus.PENDING);
        job.setUpdatedAt(LocalDateTime.now());

        jobRepository.save(job);
    }

    private void handleFailure(
            Job job,
            JobExecution execution,
            String errorMessage
    ) {

        int retries = job.getRetryCount() + 1;

        job.setRetryCount(retries);

        execution.setStatus(JobStatus.FAILED);
        execution.setErrorMessage(errorMessage);

        if (retries < MAX_RETRIES) {

            job.setStatus(JobStatus.PENDING);

            System.out.println(
                    "Retry " + retries
                            + " scheduled for: " + job.getName()
            );

        } else {

            job.setStatus(JobStatus.FAILED);

            System.out.println(
                    "Job permanently failed: " + job.getName()
            );
        }
    }

    private void scheduleNextExecution(Job job) {

        ScheduleType scheduleType = job.getScheduleType();

        if (scheduleType == null
                || scheduleType == ScheduleType.ONE_TIME) {

            job.setStatus(JobStatus.COMPLETED);
            return;
        }

        LocalDateTime currentScheduledTime =
                job.getScheduledAt();

        LocalDateTime nextScheduledTime;

        switch (scheduleType) {

            case HOURLY:

                nextScheduledTime =
                        currentScheduledTime.plusHours(1);
                break;

            case DAILY:

                nextScheduledTime =
                        currentScheduledTime.plusDays(1);
                break;

            case CRON:

                if (job.getCronExpression() == null
                        || job.getCronExpression().isBlank()) {

                    throw new IllegalArgumentException(
                            "Cron expression is required for CRON schedule"
                    );
                }

                CronExpression cron =
                        CronExpression.parse(
                                job.getCronExpression()
                        );

                nextScheduledTime =
                        cron.next(currentScheduledTime);

                if (nextScheduledTime == null) {

                    throw new IllegalArgumentException(
                            "Unable to calculate next execution time"
                    );
                }

                break;

            default:

                job.setStatus(JobStatus.COMPLETED);
                return;
        }

        job.setScheduledAt(nextScheduledTime);
        job.setRetryCount(0);
        job.setStatus(JobStatus.PENDING);

        System.out.println(
                "Next execution scheduled for: "
                        + job.getName()
                        + " | Next run: "
                        + nextScheduledTime
        );
    }
}
