package com.jobprocessor.model;

import lombok.Data;

@Data
public class JobRequest {
    private String jobType;   // e.g. "CSV_PROCESSING", "REPORT_GENERATION"
    private String payload;   // JSON string with job-specific data
}
