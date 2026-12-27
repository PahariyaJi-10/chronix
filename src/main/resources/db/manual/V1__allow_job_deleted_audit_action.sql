-- Allow soft-deletion events in job audit history.
-- Safe to re-run because the existing constraint is dropped first.

ALTER TABLE job_audit_logs
    DROP CONSTRAINT IF EXISTS job_audit_logs_action_check;

ALTER TABLE job_audit_logs
    ADD CONSTRAINT job_audit_logs_action_check
    CHECK (action IN (
        'JOB_CREATED',
        'JOB_UPDATED',
        'JOB_CANCELLED',
        'JOB_PAUSED',
        'JOB_RESUMED',
        'JOB_RETRY_REQUESTED',
        'JOB_STARTED',
        'JOB_COMPLETED',
        'JOB_FAILED',
        'JOB_MOVED_TO_DLQ',
        'JOB_REPROCESSED',
        'JOB_DELETED'
    ));
