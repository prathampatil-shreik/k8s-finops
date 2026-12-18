package com.finops.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finops.api.exception.TaskNotFoundException;
import com.finops.api.model.*;
import com.finops.api.service.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * @WebMvcTest loads only the web layer (controllers, filters, exception handlers).
 * It does NOT start a full Spring context or connect to Redis.
 * TaskService is replaced by a Mockito mock via @MockBean.
 */
@WebMvcTest(TaskController.class)
class TaskControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  TaskService taskService;

    @Test
    void postTask_validRequest_returns202() throws Exception {
        Task task = new Task("id-1", "my-task", "payload");
        when(taskService.submit(any())).thenReturn(task);

        mockMvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TaskRequest("my-task", "payload"))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value("id-1"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void postTask_missingName_returns400() throws Exception {
        mockMvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":\"data\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Failed"));
    }

    @Test
    void postTask_blankName_returns400() throws Exception {
        mockMvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TaskRequest("  ", null))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getTask_exists_returns200() throws Exception {
        Task task = new Task("id-1", "my-task", null);
        when(taskService.findById("id-1")).thenReturn(task);

        mockMvc.perform(get("/api/tasks/id-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("id-1"));
    }

    @Test
    void getTask_notFound_returns404() throws Exception {
        when(taskService.findById("missing")).thenThrow(new TaskNotFoundException("missing"));

        mockMvc.perform(get("/api/tasks/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Task Not Found"));
    }

    @Test
    void listTasks_returns200() throws Exception {
        when(taskService.findAll()).thenReturn(List.of(new Task("1", "t", null)));

        mockMvc.perform(get("/api/tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("1"));
    }

    @Test
    void stats_returns200() throws Exception {
        when(taskService.stats()).thenReturn(new TaskStats(5, 2, 1, 2, 0));

        mockMvc.perform(get("/api/tasks/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5));
    }

    @Test
    void queueStats_returns200() throws Exception {
        when(taskService.queueStats()).thenReturn(new QueueStats(3, 1));

        mockMvc.perform(get("/api/queue/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queueLength").value(3));
    }
}
