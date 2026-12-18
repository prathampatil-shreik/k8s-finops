package com.finops.api.model;

/**
 * Redis queue statistics returned by GET /api/queue/stats.
 *
 * queueLength  → LLEN tasks:queue  (pending items waiting for a worker)
 *                Used by KEDA ScaledObject to drive worker replica count.
 *
 * processingCount → tasks currently held by a worker
 *                   Used by Grafana to show active work in flight.
 */
public record QueueStats(
        long queueLength,
        long processingCount
) {}
