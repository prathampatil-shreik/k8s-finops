package com.finops.api.repository;

import com.finops.api.model.Task;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test against the live Memurai (Redis) instance on localhost:6379.
 * No Docker required — Memurai runs as a Windows service.
 *
 * Each test flushes Redis first so tests are isolated from each other
 * and from any data left by the running application.
 */
@SpringBootTest
class TaskRepositoryIntegrationTest {

    @Autowired TaskRepository repository;
    @Autowired RedisTemplate<String, Object> redisTemplate;

    @BeforeEach
    void flushRedis() {
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void save_andFindById_roundTrip() {
        Task task = new Task("t1", "hello", "world");
        repository.save(task);

        Task found = repository.findById("t1");
        assertThat(found).isNotNull();
        assertThat(found.getName()).isEqualTo("hello");
        assertThat(found.getStatus()).isEqualTo(Task.Status.PENDING);
    }

    @Test
    void enqueue_incrementsQueueLength() {
        repository.save(new Task("t2", "task", null));
        repository.enqueue("t2");

        assertThat(repository.queueLength()).isEqualTo(1);
    }

    @Test
    void findAll_returnsAllSavedTasks() {
        repository.save(new Task("t3", "a", null));
        repository.save(new Task("t4", "b", null));

        List<Task> all = repository.findAll();
        assertThat(all).hasSize(2);
    }

    @Test
    void findById_unknownId_returnsNull() {
        assertThat(repository.findById("does-not-exist")).isNull();
    }

    @Test
    void queueLength_emptyQueue_returnsZero() {
        assertThat(repository.queueLength()).isZero();
    }
}
