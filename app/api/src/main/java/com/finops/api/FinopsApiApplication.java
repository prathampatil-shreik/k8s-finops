package com.finops.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * @SpringBootApplication is a shortcut for three annotations:
 *   @Configuration      – this class can define @Bean methods
 *   @EnableAutoConfiguration – Spring Boot scans classpath and auto-configures
 *                              Redis, Actuator, web server, etc.
 *   @ComponentScan      – scans com.finops.api and sub-packages for
 *                         @Component, @Service, @Repository, @Controller
 */
@SpringBootApplication
public class FinopsApiApplication {
    public static void main(String[] args) {
        SpringApplication.run(FinopsApiApplication.class, args);
    }
}
