package com.finops.api.controller;

import com.finops.api.exception.TaskNotFoundException;
import com.finops.api.model.*;
import com.finops.api.service.TaskService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@CrossOrigin(origins = "*")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @PostMapping("/api/tasks")
    public ResponseEntity<Task> submit(@Valid @RequestBody TaskRequest request) {
        Task task = taskService.submit(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(task);
    }

    @GetMapping("/api/tasks")
    public List<Task> listAll() {
        return taskService.findAll();
    }

    @GetMapping("/api/tasks/stats")
    public TaskStats stats() {
        return taskService.stats();
    }

    @GetMapping("/api/tasks/{id}")
    public Task getById(@PathVariable String id) {
        Task task = taskService.findById(id);
        if (task == null) throw new TaskNotFoundException(id);
        return task;
    }

    @GetMapping("/api/queue/stats")
    public QueueStats queueStats() {
        return taskService.queueStats();
    }
}
