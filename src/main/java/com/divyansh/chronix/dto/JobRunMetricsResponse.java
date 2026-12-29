package com.divyansh.chronix.dto;

public class JobRunMetricsResponse {

    private long totalRuns;
    private long pendingRuns;
    private long runningRuns;
    private long completedRuns;
    private long failedRuns;
    private long cancelledRuns;
    private double successRate;
    private double failureRate;

    public JobRunMetricsResponse() {
    }

    public JobRunMetricsResponse(
            long totalRuns,
            long pendingRuns,
            long runningRuns,
            long completedRuns,
            long failedRuns,
            long cancelledRuns,
            double successRate,
            double failureRate
    ) {
        this.totalRuns = totalRuns;
        this.pendingRuns = pendingRuns;
        this.runningRuns = runningRuns;
        this.completedRuns = completedRuns;
        this.failedRuns = failedRuns;
        this.cancelledRuns = cancelledRuns;
        this.successRate = successRate;
        this.failureRate = failureRate;
    }

    public long getTotalRuns() {
        return totalRuns;
    }

    public long getPendingRuns() {
        return pendingRuns;
    }

    public long getRunningRuns() {
        return runningRuns;
    }

    public long getCompletedRuns() {
        return completedRuns;
    }

    public long getFailedRuns() {
        return failedRuns;
    }

    public long getCancelledRuns() {
        return cancelledRuns;
    }

    public double getSuccessRate() {
        return successRate;
    }

    public double getFailureRate() {
        return failureRate;
    }
}