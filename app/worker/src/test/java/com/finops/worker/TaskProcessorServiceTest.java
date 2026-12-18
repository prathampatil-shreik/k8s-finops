package com.finops.worker;

import com.finops.worker.config.WorkerConfig;
import com.finops.worker.model.Task;
import com.finops.worker.repository.TaskRepository;
import com.finops.worker.service.TaskProcessorService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskProcessorServiceTest {

    private TaskRepository repository = Mockito.mock(TaskRepository.class);

    private WorkerConfig fastConfig() {
        // Minimal processing time so tests run quickly.
        WorkerConfig cfg = new WorkerConfig();
        // Use reflection-free approach: set via @Value fields aren't settable directly,
        // so we create a subclass override for testing.
        return new WorkerConfig() {
            @Override public int getConcurrency() { return 1; }
            @Override public long getProcessingMs() { return 10; }
            @Override public long getCpuIntensity() { return 100; }
        };
    }

    @Test
    void task_completesSuccessfully() throws Exception {
        Task task = new Task();
        task.setId("t1");
        task.setName("test");
        task.setStatus(Task.Status.PENDING);
        task.setRetryCount(0);

        // First dequeue returns the task ID, subsequent calls return null (stop loop).
        when(repository.dequeue(any(Duration.class)))
                .thenReturn("t1")
                .thenReturn(null);
        when(repository.findById("t1")).thenReturn(task);

        TaskProcessorService service = new TaskProcessorService(repository, fastConfig(), new SimpleMeterRegistry());
        service.start();

        // Give the worker thread time to process the one task.
        TimeUnit.MILLISECONDS.sleep(500);
        service.stop();

        // Verify the task was saved with COMPLETED status.
        verify(repository, atLeastOnce()).save(argThat(t -> t.getStatus() == Task.Status.COMPLETED));
        verify(repository).unmarkProcessing("t1");
    }

    @Test
    void task_notFoundInRedis_isSkipped() throws Exception {
        when(repository.dequeue(any(Duration.class))).thenReturn("missing").thenReturn(null);
        when(repository.findById("missing")).thenReturn(null);

        TaskProcessorService service = new TaskProcessorService(repository, fastConfig(), new SimpleMeterRegistry());
        service.start();
        TimeUnit.MILLISECONDS.sleep(300);
        service.stop();

        // save should never be called for a task that doesn't exist.
        verify(repository, never()).save(any());
    }
}
