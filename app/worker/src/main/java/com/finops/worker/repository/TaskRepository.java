package com.finops.worker.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finops.worker.model.Task;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

@Repository
public class TaskRepository {

    // Key names must match the API's TaskRepository exactly.
    static final String KEY_PREFIX     = "task:";
    static final String QUEUE_KEY      = "tasks:queue";
    static final String PROCESSING_KEY = "tasks:processing";

    private final RedisTemplate<String, Object> redis;
    private final ObjectMapper objectMapper;

    public TaskRepository(RedisTemplate<String, Object> redis) {
        this.redis = redis;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * BRPOP blocks for up to `timeout` seconds waiting for a task ID.
     * Returns null if the queue is empty after the timeout.
     *
     * BRPOP is atomic: even with multiple worker threads/pods, each task ID
     * is delivered to exactly one consumer. This is the core reliability
     * guarantee of the Redis List queue pattern.
     */
    public String dequeue(Duration timeout) {
        var result = redis.opsForList().rightPop(QUEUE_KEY, timeout);
        return result == null ? null : result.toString();
    }

    public Task findById(String id) {
        Object raw = redis.opsForValue().get(KEY_PREFIX + id);
        if (raw == null) return null;
        return objectMapper.convertValue(raw, Task.class);
    }

    public void save(Task task) {
        redis.opsForValue().set(KEY_PREFIX + task.getId(), task);
    }

    /** Mark a task as in-flight so the API's processingCount gauge reflects it. */
    public void markProcessing(String taskId) {
        redis.opsForSet().add(PROCESSING_KEY, taskId);
    }

    /** Remove from in-flight set when done (success or failure). */
    public void unmarkProcessing(String taskId) {
        redis.opsForSet().remove(PROCESSING_KEY, taskId);
    }

    /** Push a task ID back to the front of the queue for retry. */
    public void requeue(String taskId) {
        redis.opsForList().rightPush(QUEUE_KEY, taskId);
    }
}
