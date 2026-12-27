package com.divyansh.chronix.scheduler;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobRun;
import com.divyansh.chronix.entity.JobRunStatus;
import com.divyansh.chronix.entity.JobRunTriggerType;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.executor.JobExecutor;
import com.divyansh.chronix.repository.JobRepository;
import com.divyansh.chronix.repository.JobRunRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
public class JobScheduler {

    private static final int MAX_OCCURRENCES_PER_CYCLE = 100;
    private static final int MAX_RUNS_PER_DISPATCH_CYCLE = 100;
    private static final long DISPATCH_LEASE_MINUTES = 5;

    private final JobRepository jobRepository;
    private final JobRunRepository jobRunRepository;
    private final JobExecutor jobExecutor;

    private final String schedulerId =
            "scheduler-" + UUID.randomUUID();

    public JobScheduler(
            JobRepository jobRepository,
            JobRunRepository jobRunRepository,
            JobExecutor jobExecutor
    ) {
        this.jobRepository = jobRepository;
        this.jobRunRepository = jobRunRepository;
        this.jobExecutor = jobExecutor;
    }

    @Scheduled(fixedRate = 10000)
    @Transactional
    public void checkScheduledJobs() {

        LocalDateTime now = LocalDateTime.now();

        List<Job> dueJobs =
                jobRepository.findDueJobsForUpdate(
                        List.of(JobStatus.PENDING, JobStatus.RUNNING),
                        now
                );

        for (Job job : dueJobs) {
            processDueJob(job, now);
        }

        dispatchPendingRuns(now);
    }

    private void processDueJob(Job job, LocalDateTime now) {

        // Defensive check in addition to the repository filter.
        if (job.getDeletedAt() != null) {
            return;
        }

        if (job.getDependsOn() != null) {

            Job dependency = job.getDependsOn();

            if (dependency.getDeletedAt() != null
                    || dependency.getStatus() == JobStatus.FAILED
                    || dependency.getStatus() == JobStatus.CANCELLED) {

                job.setStatus(JobStatus.CANCELLED);
                job.setUpdatedAt(now);
                jobRepository.save(job);

                System.out.println(
                        "Job cancelled because dependency failed: "
                                + job.getName()
                );

                return;
            }

            if (dependency.getStatus() != JobStatus.COMPLETED) {
                return;
            }
        }

        LocalDateTime occurrence = job.getScheduledAt();

        int created = 0;

        while (occurrence != null
                && !occurrence.isAfter(now)
                && created < MAX_OCCURRENCES_PER_CYCLE) {

            createScheduledRun(job, occurrence, now);
            created++;

            if (job.getScheduleType() == ScheduleType.ONE_TIME) {
                job.setStatus(JobStatus.RUNNING);
                break;
            }

            occurrence = calculateNextOccurrence(job, occurrence);
        }

        if (job.getScheduleType() != ScheduleType.ONE_TIME
                && occurrence != null) {
            job.setScheduledAt(occurrence);
        }

        job.setUpdatedAt(now);
        jobRepository.save(job);
    }

    private void createScheduledRun(
            Job job,
            LocalDateTime occurrence,
            LocalDateTime now
    ) {

        String occurrenceKey = occurrence.toString();

        if (jobRunRepository.findByJobIdAndOccurrenceKey(
                job.getId(),
                occurrenceKey
        ).isPresent()) {
            return;
        }

        JobRun run = new JobRun();

        run.setJob(job);
        run.setStatus(JobRunStatus.PENDING);
        run.setTriggerType(JobRunTriggerType.SCHEDULED);
        run.setOccurrenceKey(occurrenceKey);
        run.setScheduledFor(occurrence);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        run.setAttemptCount(0);

        jobRunRepository.save(run);

        System.out.println(
                "Created scheduled JobRun: "
                        + job.getName()
                        + " | Occurrence: "
                        + occurrenceKey
        );
    }

    private LocalDateTime calculateNextOccurrence(
            Job job,
            LocalDateTime currentOccurrence
    ) {

        return switch (job.getScheduleType()) {

            case DAILY -> currentOccurrence.plusDays(1);

            case HOURLY -> currentOccurrence.plusHours(1);

            case CRON -> {
                if (job.getCronExpression() == null
                        || job.getCronExpression().isBlank()) {
                    throw new IllegalStateException(
                            "Cron expression is missing for job "
                                    + job.getId()
                    );
                }

                CronExpression cron =
                        CronExpression.parse(job.getCronExpression());

                LocalDateTime next = cron.next(currentOccurrence);

                if (next == null) {
                    throw new IllegalStateException(
                            "No next cron occurrence for job "
                                    + job.getId()
                    );
                }

                yield next;
            }

            case ONE_TIME -> null;
        };
    }

    private void dispatchPendingRuns(LocalDateTime now) {

        List<JobRun> pendingRuns =
                jobRunRepository.findDispatchableRuns(
                        JobRunStatus.PENDING,
                        now,
                        PageRequest.of(
                                0,
                                MAX_RUNS_PER_DISPATCH_CYCLE
                        )
                );

        for (JobRun candidate : pendingRuns) {

            int claimed = jobRunRepository.claimDispatch(
                    candidate.getId(),
                    JobRunStatus.PENDING,
                    schedulerId,
                    now,
                    now.plusMinutes(DISPATCH_LEASE_MINUTES)
            );

            if (claimed != 1) {
                continue;
            }

            JobRun run = jobRunRepository
                    .findById(candidate.getId())
                    .orElse(null);

            if (run == null) {
                continue;
            }

            Job job = run.getJob();

            // A deletion may have happened after the candidate was read.
            if (job.getDeletedAt() != null) {
                run.setDispatchOwner(null);
                run.setDispatchUntil(null);
                run.setUpdatedAt(now);
                jobRunRepository.save(run);
                continue;
            }

            if (job.getStatus() == JobStatus.PAUSED
                    || job.getStatus() == JobStatus.CANCELLED) {

                run.setDispatchOwner(null);
                run.setDispatchUntil(null);
                run.setUpdatedAt(now);
                jobRunRepository.save(run);

                continue;
            }

            System.out.println(
                    "Dispatching JobRun: "
                            + run.getId()
                            + " | Job: "
                            + job.getName()
                            + " | Scheduler: "
                            + schedulerId
            );

            jobExecutor.execute(job, run);
        }
    }
}