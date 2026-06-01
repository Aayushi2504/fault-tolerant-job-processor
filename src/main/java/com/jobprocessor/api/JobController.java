package com.jobprocessor.api;

import com.jobprocessor.model.Job;
import com.jobprocessor.model.JobRequest;
import com.jobprocessor.service.JobService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;

    /**
     * Submit a new job for async processing.
     *
     * POST /jobs
     * {
     *   "jobType": "CSV_PROCESSING",
     *   "payload": "{\"fileKey\": \"uploads/data.csv\"}"
     * }
     *
     * Returns 202 Accepted with jobId and PENDING status.
     */
    @PostMapping
    public ResponseEntity<Job> submitJob(@RequestBody JobRequest request) {
        Job job = jobService.submitJob(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(job);
    }

    /**
     * Get current status of a job.
     *
     * GET /jobs/{jobId}
     */
    @GetMapping("/{jobId}")
    public ResponseEntity<Job> getJob(@PathVariable String jobId) {
        Job job = jobService.getJob(jobId);
        return ResponseEntity.ok(job);
    }

    /**
     * Operational metrics — throughput, status counts, latency.
     *
     * GET /jobs/stats
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        return ResponseEntity.ok(jobService.getStats());
    }
}
