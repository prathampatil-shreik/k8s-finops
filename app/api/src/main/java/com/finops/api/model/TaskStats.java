package com.finops.api.model;

/**
 * Aggregated task counts returned by GET /api/tasks/stats.
 * Used by the frontend dashboard and Grafana panels.
 */
public record TaskStats(
        long total,
        long pending,
        long processing,
        long completed,
        long failed
) {}
