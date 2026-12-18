package com.finops.worker.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * Worker tuning parameters injected from environment variables.
 *
 * WORKER_CONCURRENCY      — how many tasks run in parallel per pod.
 *                           Increase this to saturate CPU for HPA experiments.
 *
 * TASK_PROCESSING_MS      — minimum simulated processing time per task (ms).
 *                           Increase to slow throughput and grow the queue,
 *                           which triggers KEDA to scale up workers.
 *
 * CPU_INTENSITY           — iterations of a CPU-burn loop per task (0 = off).
 *                           Increase to drive process_cpu_usage metric up,
 *                           which triggers HPA CPU-based scaling.
 */
@Configuration
public class WorkerConfig {

    @Value("${WORKER_CONCURRENCY:2}")
    private int concurrency;

    @Value("${TASK_PROCESSING_MS:2000}")
    private long processingMs;

    @Value("${CPU_INTENSITY:100000}")
    private long cpuIntensity;

    public int getConcurrency() { return concurrency; }
    public long getProcessingMs() { return processingMs; }
    public long getCpuIntensity() { return cpuIntensity; }
}
