
package com.divyansh.chronix;

import com.divyansh.chronix.entity.Job;
import com.divyansh.chronix.entity.JobExecution;
import com.divyansh.chronix.entity.JobStatus;
import com.divyansh.chronix.entity.ScheduleType;
import com.divyansh.chronix.executor.JobExecutor;
import com.divyansh.chronix.repository.JobExecutionRepository;
import com.divyansh.chronix.repository.JobRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JobExecutionFlowIntegrationTest {

    @Autowired
    private JobExecutor jobExecutor;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobExecutionRepository jobExecutionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void successfulJobShouldCompleteAndReleaseLock() throws Exception {

        Job job = createJob("Successful Integration Test", "SUCCESS");
        Long jobId = job.getId();

        try {
            jobExecutor.execute(job);

            JobExecution execution = waitForAttempt(jobId, 1);

            Job savedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, savedJob.getStatus());
            assertEquals(JobStatus.COMPLETED, execution.getStatus());
            assertNotNull(execution.getFinishedAt());

            assertEquals(
                    0,
                    getLockCount(jobId),
                    "Distributed lock should be released"
            );

        } finally {
            cleanup(jobId);
        }
    }

    @Test
    void permanentlyFailingJobShouldMoveToDeadLetterQueue()
            throws Exception {

        Job job = createJob("Permanent Failure Test", "FAIL");
        Long jobId = job.getId();

        try {

            for (int attempt = 1; attempt <= 3; attempt++) {

                Job currentJob = jobRepository.findById(jobId)
                        .orElseThrow();

                jobExecutor.execute(currentJob);

                JobExecution execution = waitForAttempt(jobId, attempt);

                assertEquals(JobStatus.FAILED, execution.getStatus());
                assertEquals(attempt, execution.getAttemptNumber());

                Job updatedJob = jobRepository.findById(jobId)
                        .orElseThrow();

                if (attempt < 3) {
                    assertEquals(JobStatus.PENDING, updatedJob.getStatus());
                } else {
                    assertEquals(JobStatus.FAILED, updatedJob.getStatus());
                }
            }

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobIdOrderByStartedAtDesc(jobId);

            assertEquals(3, executions.size());

            Job finalJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(3, finalJob.getRetryCount());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            assertEquals(1, dlqCount);

            Integer attempts = jdbcTemplate.queryForObject(
                    "SELECT attempt_count FROM dead_letter_jobs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            String errorMessage = jdbcTemplate.queryForObject(
                    "SELECT error_message FROM dead_letter_jobs WHERE job_id = ?",
                    String.class,
                    jobId
            );

            String payload = jdbcTemplate.queryForObject(
                    "SELECT payload FROM dead_letter_jobs WHERE job_id = ?",
                    String.class,
                    jobId
            );

            assertEquals(3, attempts);
            assertEquals("Simulated job failure", errorMessage);
            assertEquals("FAIL", payload);

            assertEquals(
                    0,
                    getLockCount(jobId),
                    "Distributed lock should be released after failure"
            );

        } finally {
            cleanup(jobId);
        }
    }

    @Test
    void failedJobShouldRecoverAndCompleteOnRetry() throws Exception {

        Job job = createJob("Transient Failure Recovery Test", "FAIL");
        Long jobId = job.getId();

        try {

            jobExecutor.execute(job);

            JobExecution firstExecution = waitForAttempt(jobId, 1);

            assertEquals(JobStatus.FAILED, firstExecution.getStatus());

            Job failedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(JobStatus.PENDING, failedJob.getStatus());
            assertEquals(1, failedJob.getRetryCount());

            failedJob.setPayload("SUCCESS");
            jobRepository.saveAndFlush(failedJob);

            Job retryJob = jobRepository.findById(jobId)
                    .orElseThrow();

            jobExecutor.execute(retryJob);

            JobExecution secondExecution = waitForAttempt(jobId, 2);

            assertEquals(JobStatus.COMPLETED, secondExecution.getStatus());
            assertEquals(2, secondExecution.getAttemptNumber());

            Job completedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, completedJob.getStatus());
            assertEquals(1, completedJob.getRetryCount());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            assertEquals(0, dlqCount);

            assertEquals(
                    0,
                    getLockCount(jobId),
                    "Distributed lock should be released"
            );

        } finally {
            cleanup(jobId);
        }
    }

    @Test
    void timedOutJobShouldFailAndReleaseLock() throws Exception {

        Job job = createJob("Job Timeout Integration Test", "TIMEOUT");
        Long jobId = job.getId();

        try {

            jobExecutor.execute(job);

            JobExecution execution = waitForAttempt(jobId, 1);

            assertEquals(JobStatus.FAILED, execution.getStatus());
            assertNotNull(execution.getFinishedAt());

            assertEquals(
                    "Job execution timed out after 10 seconds",
                    execution.getErrorMessage()
            );

            Job updatedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(JobStatus.PENDING, updatedJob.getStatus());
            assertEquals(1, updatedJob.getRetryCount());

            Integer dlqCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                    Integer.class,
                    jobId
            );

            assertEquals(0, dlqCount);

            assertEquals(
                    0,
                    getLockCount(jobId),
                    "Distributed lock should be released after timeout"
            );

        } finally {
            cleanup(jobId);
        }
    }

@Test
void repeatedlyTimedOutJobShouldMoveToDeadLetterQueueExactlyOnce()
        throws Exception {

    Job job = createJob("Repeated Timeout Integration Test", "TIMEOUT");
    Long jobId = job.getId();

    try {

        for (int attempt = 1; attempt <= 3; attempt++) {

            Job currentJob = jobRepository.findById(jobId)
                    .orElseThrow();

            jobExecutor.execute(currentJob);

            JobExecution execution = waitForAttempt(jobId, attempt);

            assertEquals(JobStatus.FAILED, execution.getStatus());
            assertEquals(attempt, execution.getAttemptNumber());

            assertEquals(
                    "Job execution timed out after 10 seconds",
                    execution.getErrorMessage()
            );

            Job updatedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            if (attempt < 3) {
                assertEquals(JobStatus.PENDING, updatedJob.getStatus());
            } else {
                assertEquals(JobStatus.FAILED, updatedJob.getStatus());
            }

            assertEquals(attempt, updatedJob.getRetryCount());
        }

        List<JobExecution> executions =
                jobExecutionRepository
                        .findByJobIdOrderByStartedAtDesc(jobId);

        assertEquals(3, executions.size());

        Integer dlqCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dead_letter_jobs WHERE job_id = ?",
                Integer.class,
                jobId
        );

        assertEquals(1, dlqCount);

        Integer attempts = jdbcTemplate.queryForObject(
                "SELECT attempt_count FROM dead_letter_jobs WHERE job_id = ?",
                Integer.class,
                jobId
        );

        assertEquals(3, attempts);

        String errorMessage = jdbcTemplate.queryForObject(
                "SELECT error_message FROM dead_letter_jobs WHERE job_id = ?",
                String.class,
                jobId
        );

        assertEquals(
                "Job execution timed out after 10 seconds",
                errorMessage
        );

        String payload = jdbcTemplate.queryForObject(
                "SELECT payload FROM dead_letter_jobs WHERE job_id = ?",
                String.class,
                jobId
        );

        assertEquals("TIMEOUT", payload);

        assertEquals(
                0,
                getLockCount(jobId),
                "Distributed lock should be released after timeout"
        );

    } finally {
        cleanup(jobId);
    }
}

    @Test
    void multipleWorkersShouldNotExecuteSameJobSimultaneously()
            throws Exception {

        Job job = createJob("Multi Worker Integration Test", "SUCCESS");
        Long jobId = job.getId();

        CountDownLatch startSignal = new CountDownLatch(1);

        Thread worker1 = new Thread(() -> {
            try {
                startSignal.await();

                Job workerJob = jobRepository.findById(jobId)
                        .orElseThrow();

                jobExecutor.execute(workerJob);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        Thread worker2 = new Thread(() -> {
            try {
                startSignal.await();

                Job workerJob = jobRepository.findById(jobId)
                        .orElseThrow();

                jobExecutor.execute(workerJob);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        try {

            worker1.start();
            worker2.start();

            startSignal.countDown();

            worker1.join();
            worker2.join();

            JobExecution execution = waitForAttempt(jobId, 1);

            assertEquals(
                    JobStatus.COMPLETED,
                    execution.getStatus()
            );

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobIdOrderByStartedAtDesc(jobId);

            assertEquals(
                    1,
                    executions.size(),
                    "Only one worker should execute the same job"
            );

            Job updatedJob = jobRepository.findById(jobId)
                    .orElseThrow();

            assertEquals(JobStatus.COMPLETED, updatedJob.getStatus());

            assertEquals(
                    0,
                    getLockCount(jobId),
                    "Distributed lock should be released"
            );

        } finally {
            cleanup(jobId);
        }
    }

    private Job createJob(String name, String payload) {

        Job job = new Job();

        job.setName(name);
        job.setStatus(JobStatus.PENDING);
        job.setScheduleType(ScheduleType.ONE_TIME);
        job.setScheduledAt(LocalDateTime.now().plusDays(1));
        job.setCreatedAt(LocalDateTime.now());
        job.setUpdatedAt(LocalDateTime.now());
        job.setRetryCount(0);
        job.setPayload(payload);

        return jobRepository.saveAndFlush(job);
    }

    private JobExecution waitForAttempt(
            Long jobId,
            int expectedAttempt
    ) throws InterruptedException {

        long deadline = System.nanoTime() + 45_000_000_000L;

        while (System.nanoTime() < deadline) {

            List<JobExecution> executions =
                    jobExecutionRepository
                            .findByJobIdOrderByStartedAtDesc(jobId);

            if (!executions.isEmpty()) {

                JobExecution latest = executions.get(0);

                if (executions.size() >= expectedAttempt
                        && latest.getAttemptNumber() != null
                        && latest.getAttemptNumber() == expectedAttempt
                        && latest.getFinishedAt() != null
                        && latest.getStatus() != JobStatus.RUNNING) {

                    return latest;
                }
            }

            Thread.sleep(200);
        }

        fail("Timed out waiting for execution attempt "
                + expectedAttempt + " for job " + jobId);

        return null;
    }

    // Counts only currently active locks.
    // Released and expired lock rows are intentionally retained
    // to preserve fencing-token history.
    private int getLockCount(Long jobId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM job_locks
                WHERE job_id = ?
                  AND expires_at > CURRENT_TIMESTAMP
                """,
                Integer.class,
                jobId
        );
    }

    private void cleanup(Long jobId) {

        jdbcTemplate.update(
                "DELETE FROM job_audit_logs WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM dead_letter_jobs WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM job_executions WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM job_locks WHERE job_id = ?",
                jobId
        );

        jdbcTemplate.update(
                "DELETE FROM jobs WHERE id = ?",
                jobId
        );
    }
}
