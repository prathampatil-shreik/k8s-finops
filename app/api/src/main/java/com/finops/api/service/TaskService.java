package com.finops.api.service;

import com.finops.api.model.*;
import com.finops.api.repository.TaskRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Task business logic and Micrometer instrumentation.
 *
 * ── Metrics and their Kubernetes / Grafana purpose ──────────────────────────
 *
 * finops_tasks_submitted_total   Counter
 *   Incremented on every successful task submission.
 *   Grafana: rate(finops_tasks_submitted_total[1m]) → submission throughput panel.
 *   HPA:     not used directly, but feeds into queue-length indirectly.
 *
 * finops_queue_length            Gauge
 *   Current Redis queue depth sampled on every scrape.
 *   KEDA:    ScaledObject.triggers[redis].listLength threshold drives worker replicas.
 *   Grafana: queue depth over time panel.
 *
 * finops_tasks_processing        Gauge
 *   Tasks currently held by a worker (in-flight work).
 *   Grafana: shows active concurrency vs queue depth.
 *
 * HTTP metrics (http_server_requests_seconds_*) are emitted automatically
 * by Spring Boot Actuator + Micrometer for every request:
 *   _count  → request rate  → HPA custom metric via Prometheus Adapter
 *   _sum    → total latency
 *   _bucket → histogram buckets → p95 latency via histogram_quantile(0.95,...)
 *             HPA can scale on p95 latency exceeding an SLO threshold.
 *
 * JVM metrics (jvm_memory_used_bytes, process_cpu_usage) are emitted
 * automatically by the JvmMeterBinder registered by the actuator.
 *   VPA:     reads actual CPU/memory usage to set right-sized requests/limits.
 *   Grafana: JVM health panels.
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);

    private final TaskRepository repository;
    private final MeterRegistry meterRegistry;

    private Counter submittedCounter;

    public TaskService(TaskRepository repository, MeterRegistry meterRegistry) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
    }

    /**
     * @PostConstruct runs after Spring injects all dependencies.
     * We register gauges here because Gauge.builder requires a reference to
     * a live object (the repository) that must already be injected.
     */
    @PostConstruct
    public void initMetrics() {
        submittedCounter = Counter.builder("finops.tasks.submitted")
                .description("Total tasks submitted via the API")
                .register(meterRegistry);

        // Gauges pull their value lazily on each Prometheus scrape.
        // We pass a lambda so the gauge always reflects the current Redis state.
        Gauge.builder("finops.queue.length", repository, TaskRepository::queueLength)
                .description("Current Redis queue depth (pending tasks)")
                .register(meterRegistry);

        Gauge.builder("finops.tasks.processing", repository, TaskRepository::processingCount)
                .description("Tasks currently being processed by workers")
                .register(meterRegistry);
    }

    /** Create a new task, persist it, enqueue it, and record the metric. */
    public Task submit(TaskRequest request) {
        String id = UUID.randomUUID().toString();
        Task task = new Task(id, request.name(), request.payload());

        repository.save(task);
        repository.enqueue(id);
        submittedCounter.increment();

        log.info("Task submitted id={} name={}", id, request.name());
        return task;
    }

    public Task findById(String id) {
        return repository.findById(id);
    }

    public List<Task> findAll() {
        return repository.findAll();
    }

    public TaskStats stats() {
        List<Task> all = repository.findAll();
        long pending    = all.stream().filter(t -> Task.Status.PENDING.equals(t.getStatus())).count();
        long processing = all.stream().filter(t -> Task.Status.PROCESSING.equals(t.getStatus())).count();
        long completed  = all.stream().filter(t -> Task.Status.COMPLETED.equals(t.getStatus())).count();
        long failed     = all.stream().filter(t -> Task.Status.FAILED.equals(t.getStatus())).count();
        return new TaskStats(all.size(), pending, processing, completed, failed);
    }

    public QueueStats queueStats() {
        return new QueueStats(repository.queueLength(), repository.processingCount());
    }
}
