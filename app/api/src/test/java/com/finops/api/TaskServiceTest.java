package com.finops.api;

import com.finops.api.model.Task;
import com.finops.api.model.TaskRequest;
import com.finops.api.repository.TaskRepository;
import com.finops.api.service.TaskService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TaskServiceTest {

    private TaskRepository repository;
    private TaskService service;

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(TaskRepository.class);
        // SimpleMeterRegistry is an in-memory registry — no Prometheus server needed.
        service = new TaskService(repository, new SimpleMeterRegistry());
        service.initMetrics();
    }

    @Test
    void submit_savesAndEnqueuesTask() {
        TaskRequest req = new TaskRequest("test-task", "some payload");

        Task result = service.submit(req);

        assertThat(result.getId()).isNotBlank();
        assertThat(result.getName()).isEqualTo("test-task");
        assertThat(result.getStatus()).isEqualTo(Task.Status.PENDING);
        verify(repository).save(any(Task.class));
        verify(repository).enqueue(result.getId());
    }

    @Test
    void submit_withNullPayload_stillSucceeds() {
        TaskRequest req = new TaskRequest("no-payload-task", null);
        Task result = service.submit(req);
        assertThat(result.getStatus()).isEqualTo(Task.Status.PENDING);
    }

    @Test
    void findById_delegatesToRepository() {
        Task task = new Task("abc", "name", "payload");
        when(repository.findById("abc")).thenReturn(task);

        Task found = service.findById("abc");

        assertThat(found.getId()).isEqualTo("abc");
    }

    @Test
    void stats_countsCorrectly() {
        Task pending    = new Task("1", "a", null);
        Task completed  = new Task("2", "b", null);
        completed.setStatus(Task.Status.COMPLETED);

        when(repository.findAll()).thenReturn(java.util.List.of(pending, completed));

        var stats = service.stats();
        assertThat(stats.total()).isEqualTo(2);
        assertThat(stats.pending()).isEqualTo(1);
        assertThat(stats.completed()).isEqualTo(1);
    }
}
