package com.finops.api.model;

import java.time.Instant;

/**
 * Central task entity persisted in Redis.
 *
 * Lifecycle:  PENDING → PROCESSING → COMPLETED
 *                                  → FAILED
 *
 * We use a plain class (not a record) because task state mutates
 * as the worker progresses through the lifecycle.
 *
 * Redis storage strategy:
 *   - Key  "task:{id}"  → JSON string (full task object)
 *   - List "tasks:queue"→ task IDs waiting to be processed
 *   - Set  "tasks:all"  → all known task IDs (for listing)
 *
 * Using a Redis List (LPUSH / BRPOP) as the queue gives us:
 *   - Atomic push and pop (no lost tasks under concurrent workers)
 *   - O(1) enqueue and dequeue
 *   - Monitorable queue length via LLEN
 */
public class Task {

    public enum Status { PENDING, PROCESSING, COMPLETED, FAILED }

    private String id;
    private String name;
    private String payload;
    private Status status;
    private String createdAt;
    private String updatedAt;
    private String completedAt;
    private Long processingDurationMs;
    private Integer retryCount;
    private String errorMessage;

    public Task() {}

    public Task(String id, String name, String payload) {
        this.id = id;
        this.name = name;
        this.payload = payload;
        this.status = Status.PENDING;
        this.createdAt = Instant.now().toString();
        this.updatedAt = this.createdAt;
        this.retryCount = 0;
    }

    // ── Getters and setters ──────────────────────────────────────────────────

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }

    public Long getProcessingDurationMs() { return processingDurationMs; }
    public void setProcessingDurationMs(Long processingDurationMs) { this.processingDurationMs = processingDurationMs; }

    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
}
