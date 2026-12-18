package com.finops.api.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finops.api.model.Task;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Redis data layout:
 *
 *   task:{id}      STRING  JSON-serialized Task object
 *   tasks:queue    LIST    task IDs waiting to be processed  (LPUSH / BRPOP)
 *   tasks:all      SET     all known task IDs                (SADD / SMEMBERS)
 *   tasks:processing SET   task IDs currently being worked   (SADD / SREM)
 *
 * Why a Redis LIST for the queue?
 *   LPUSH is O(1) and atomic. BRPOP blocks until an item is available and
 *   pops atomically — no two workers can receive the same task ID.
 *   LLEN gives us queue depth in O(1) for KEDA and Prometheus metrics.
 *
 * Why a Redis SET for tasks:all?
 *   SMEMBERS returns all IDs in O(N). SCARD gives total count in O(1).
 *   Sets deduplicate automatically so re-submitting the same ID is safe.
 */
@Repository
public class TaskRepository {

    static final String KEY_PREFIX      = "task:";
    static final String QUEUE_KEY       = "tasks:queue";
    static final String ALL_TASKS_KEY   = "tasks:all";
    static final String PROCESSING_KEY  = "tasks:processing";

    private final RedisTemplate<String, Object> redis;
    private final ObjectMapper objectMapper;

    public TaskRepository(RedisTemplate<String, Object> redis) {
        this.redis = redis;
        this.objectMapper = new ObjectMapper();
    }

    /** Persist the full task object and register its ID in the all-tasks set. */
    public void save(Task task) {
        redis.opsForValue().set(taskKey(task.getId()), task);
        redis.opsForSet().add(ALL_TASKS_KEY, task.getId());
    }

    /** Push the task ID onto the tail of the queue list (workers pop from tail). */
    public void enqueue(String taskId) {
        redis.opsForList().leftPush(QUEUE_KEY, taskId);
    }

    /** Retrieve a task by ID. Returns null if not found. */
    public Task findById(String id) {
        Object raw = redis.opsForValue().get(taskKey(id));
        if (raw == null) return null;
        return objectMapper.convertValue(raw, Task.class);
    }

    /** Return all tasks. Iterates the all-tasks set then fetches each object. */
    public List<Task> findAll() {
        Set<Object> ids = redis.opsForSet().members(ALL_TASKS_KEY);
        if (ids == null || ids.isEmpty()) return List.of();
        return ids.stream()
                .map(id -> findById(id.toString()))
                .filter(Objects::nonNull)
                .toList();
    }

    /** Number of tasks waiting in the queue (used by KEDA and Prometheus). */
    public long queueLength() {
        Long len = redis.opsForList().size(QUEUE_KEY);
        return len == null ? 0 : len;
    }

    /** Number of tasks currently being processed by workers. */
    public long processingCount() {
        Long count = redis.opsForSet().size(PROCESSING_KEY);
        return count == null ? 0 : count;
    }

    /** Count tasks in a given status by scanning all tasks. */
    public long countByStatus(Task.Status status) {
        return findAll().stream()
                .filter(t -> status.equals(t.getStatus()))
                .count();
    }

    private String taskKey(String id) {
        return KEY_PREFIX + id;
    }
}
