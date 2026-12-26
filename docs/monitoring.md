# Chronix Monitoring

Chronix uses Prometheus and Grafana to monitor distributed job execution
across multiple Spring Boot application instances.

## Monitoring Architecture

- Chronix application instance 1: localhost:8300
- Chronix application instance 2: localhost:8301
- Prometheus: localhost:9090
- Grafana: localhost:3000
- Metrics endpoint: /actuator/prometheus

Prometheus scrapes both Chronix instances every 5 seconds.

## Metrics

### Live Metrics

| Metric | Description |
|---|---|
| chronix_jobs_active | Currently active executions |
| chronix_jobs_completed_total | Live completed executions |
| chronix_jobs_failed_total | Live failed execution attempts |
| chronix_jobs_retried_total | Live retry attempts |
| chronix_jobs_execution_duration_seconds | Live execution duration |

### Persistent Metrics

| Metric | Description |
|---|---|
| chronix_jobs_persisted_completed | Lifetime completed runs |
| chronix_jobs_persisted_failed | Lifetime failed runs |
| chronix_jobs_persisted_attempts | Lifetime execution attempts |
| chronix_jobs_persisted_additional_attempts | Additional retry attempts |
| chronix_jobs_persisted_execution_duration_average | Lifetime average execution duration |
| chronix_jobs_persisted_execution_duration_maximum | Lifetime maximum execution duration |

Persistent metrics are backed by PostgreSQL and survive application restarts.

## Useful PromQL Queries

Total completed runs:

    max(chronix_jobs_persisted_completed)

Total failed runs:

    max(chronix_jobs_persisted_failed)

Total execution attempts:

    max(chronix_jobs_persisted_attempts)

Additional retry attempts:

    max(chronix_jobs_persisted_additional_attempts)

Active jobs across instances:

    sum(chronix_jobs_active)

Completed executions by instance:

    chronix_jobs_completed_total

Average live execution duration:

    sum(chronix_jobs_execution_duration_seconds_sum)
    /
    sum(chronix_jobs_execution_duration_seconds_count)

## Grafana Dashboard

The Chronix dashboard provides:

- Live job execution overview
- Completed and failed run distribution
- Job execution trends
- Per-instance execution activity
- Average and maximum execution duration
- Persistent execution and retry statistics

Open Grafana at http://localhost:3000.
