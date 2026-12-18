package com.finops.api.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for POST /api/tasks.
 *
 * @NotBlank  rejects null, empty string, and whitespace-only strings.
 * @Size      prevents excessively large payloads reaching Redis.
 *
 * Spring's @Valid on the controller parameter triggers these constraints
 * before the method body executes. A violation throws
 * MethodArgumentNotValidException which our GlobalExceptionHandler maps
 * to a 400 response.
 */
public record TaskRequest(

        @NotBlank(message = "Task name is required")
        @Size(max = 100, message = "Task name must not exceed 100 characters")
        String name,

        @Size(max = 1000, message = "Payload must not exceed 1000 characters")
        String payload
) {}
