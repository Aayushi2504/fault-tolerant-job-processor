package com.jobprocessor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class JobProcessorApplication {
    public static void main(String[] args) {
        SpringApplication.run(JobProcessorApplication.class, args);
    }
}
