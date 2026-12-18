package com.finops.worker.service;

import com.finops.worker.config.WorkerConfig;
import com.finops.worker.model.Task;
import com.finops.worker.repository.TaskRepository;
import io.micrometer.core.instrument.*;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Worker metrics and their Kubernetes purpose:
 *
 * finops_worker_tasks_processed_total  Counter (labels: status=completed|failed)
 *   Rate of completed/failed tasks.
 *   Grafana: throughput panel. KEDA: can use as a scaling trigger.
 *
 * finops_worker_task_duration_seconds  Timer (histogram)
 *   Processing time distribution.
 *   Grafana: p50/p95/p99 processing latency panels.
 *
 * finops_worker_active_threads         Gauge
 *   Threads currently processing a task.
 *   Grafana: worker saturation panel. VPA: correlates with CPU usage.
 */
@Service
public class TaskProcessorService {

    private static final Logger log = LoggerFactory.getLogger(TaskProcessorService.class);
    private static final int MAX_RETRIES = 3;

    private final TaskRepository repository;
    private final WorkerConfig config;
    private final MeterRegistry meterRegistry;

    private ExecutorService executor;
    private volatile boolean running = true;

    private Counter completedCounter;
    private Counter failedCounter;
    private Timer durationTimer;
    private final AtomicInteger activeThreads = new AtomicInteger(0);

    public TaskProcessorService(TaskRepository repository, WorkerConfig config,
                                MeterRegistry meterRegistry) {
        this.repository = repository;
        this.config = config;
        this.meterRegistry = meterRegistry;
    }

    @PostConstruct
    public void start() {
        completedCounter = Counter.builder("finops.worker.tasks.processed")
                .tag("status", "completed")
                .description("Tasks successfully processed")
                .register(meterRegistry);

        failedCounter = Counter.builder("finops.worker.tasks.processed")
                .tag("status", "failed")
                .description("Tasks that failed after retries")
                .register(meterRegistry);

        durationTimer = Timer.builder("finops.worker.task.duration")
                .description("Task processing duration")
                .publishPercentileHistogram()   // enables histogram_quantile in Prometheus
                .register(meterRegistry);

        Gauge.builder("finops.worker.active.threads", activeThreads, AtomicInteger::get)
                .description("Worker threads currently processing a task")
                .register(meterRegistry);

        // Create a fixed thread pool with one thread per configured concurrency slot.
        // Each thread runs an infinite loop: dequeue → process → update → repeat.
        executor = Executors.newFixedThreadPool(config.getConcurrency(),
                r -> new Thread(r, "worker-thread"));

        for (int i = 0; i < config.getConcurrency(); i++) {
            executor.submit(this::workerLoop);
        }

        log.info("Worker started with {} threads, processingMs={}, cpuIntensity={}",
                config.getConcurrency(), config.getProcessingMs(), config.getCpuIntensity());
    }

    @PreDestroy
    public void stop() {
        running = false;
        executor.shutdownNow();
    }

    // ── Worker loop ──────────────────────────────────────────────────────────

    private void workerLoop() {
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                // Block for up to 2 seconds waiting for a task ID.
                // If nothing arrives we loop back and check `running` again.
                String taskId = repository.dequeue(Duration.ofSeconds(2));
                if (taskId == null) continue;

                processTask(taskId);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                log.error("Unexpected error in worker loop", e);
            }
        }
    }

    private void processTask(String taskId) throws InterruptedException {
        Task task = repository.findById(taskId);
        if (task == null) {
            log.warn("Task not found in Redis, skipping id={}", taskId);
            return;
        }

        activeThreads.incrementAndGet();
        repository.markProcessing(taskId);

        task.setStatus(Task.Status.PROCESSING);
        task.setUpdatedAt(Instant.now().toString());
        repository.save(task);

        Instant start = Instant.now();
        try {
            simulateWork();

            long durationMs = Duration.between(start, Instant.now()).toMillis();
            task.setStatus(Task.Status.COMPLETED);
            task.setCompletedAt(Instant.now().toString());
            task.setUpdatedAt(task.getCompletedAt());
            task.setProcessingDurationMs(durationMs);
            repository.save(task);

            durationTimer.record(durationMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            completedCounter.increment();
            log.info("Task completed id={} durationMs={}", taskId, durationMs);

        } catch (Exception e) {
            int retries = task.getRetryCount() == null ? 0 : task.getRetryCount();
            if (retries < MAX_RETRIES) {
                task.setRetryCount(retries + 1);
                task.setStatus(Task.Status.PENDING);
                task.setUpdatedAt(Instant.now().toString());
                repository.save(task);
                repository.requeue(taskId);
                log.warn("Task failed, retrying id={} attempt={}", taskId, retries + 1);
            } else {
                task.setStatus(Task.Status.FAILED);
                task.setUpdatedAt(Instant.now().toString());
                task.setErrorMessage(e.getMessage());
                repository.save(task);
                failedCounter.increment();
                log.error("Task permanently failed id={}", taskId, e);
            }
        } finally {
            repository.unmarkProcessing(taskId);
            activeThreads.decrementAndGet();
        }
    }

    /**
     * Simulates configurable CPU and time workload.
     *
     * Thread.sleep simulates I/O wait (network call, DB query).
     * The arithmetic loop simulates CPU computation.
     *
     * In Kubernetes experiments:
     *   - Increase TASK_PROCESSING_MS to slow throughput → queue grows → KEDA scales workers.
     *   - Increase CPU_INTENSITY to raise process_cpu_usage → HPA scales on CPU.
     */
    private void simulateWork() throws InterruptedException {
        Thread.sleep(config.getProcessingMs());

        // CPU burn: tight arithmetic loop, result used to prevent JIT elimination.
        long result = 0;
        for (long i = 0; i < config.getCpuIntensity(); i++) {
            result += (long) Math.sqrt(i) * i;
        }
        // Prevent dead-code elimination by the JIT compiler.
        if (result < 0) throw new RuntimeException("Unexpected negative result");
    }
}
