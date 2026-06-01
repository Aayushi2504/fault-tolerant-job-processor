package com.jobprocessor.service;

import com.jobprocessor.model.Job;
import com.jobprocessor.model.JobRequest;
import com.jobprocessor.model.JobStatus;
import com.jobprocessor.repository.JobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobService {

    private final JobRepository jobRepository;
    private final SqsClient sqsClient;

    @Value("${aws.sqs.queue-url}")
    private String queueUrl;

    /**
     * Submit a new job: persist to DynamoDB as PENDING, then enqueue to SQS.
     * Returns immediately — processing is fully async.
     */
    public Job submitJob(JobRequest request) {
        String jobId = UUID.randomUUID().toString();

        Job job = Job.builder()
                .jobId(jobId)
                .jobType(request.getJobType())
                .payload(request.getPayload())
                .status(JobStatus.PENDING.name())
                .createdAt(Instant.now().toString())
                .updatedAt(Instant.now().toString())
                .retryCount(0)
                .build();

        // 1. Persist first — if SQS send fails, job is at least tracked
        jobRepository.save(job);

        // 2. Enqueue for async processing
        sqsClient.sendMessage(SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody(jobId)
                .messageGroupId("jobs")           // for FIFO queues
                .messageDeduplicationId(jobId)    // exactly-once at SQS level
                .build());

        log.info("Job {} submitted with type {}", jobId, request.getJobType());
        return job;
    }

    public Job getJob(String jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new RuntimeException("Job not found: " + jobId));
    }

    /**
     * Operational metrics endpoint — returns real-time counts by status
     * and a placeholder for average latency (implement with DynamoDB scan or CloudWatch).
     */
    public Map<String, Object> getStats() {
        // In production: use DynamoDB scan with FilterExpression or CloudWatch metrics
        // For the skeleton, returns structure — wire up actual counts when building
        return Map.of(
                "note", "Wire up DynamoDB scan or CloudWatch for live counts",
                "statuses", Map.of(
                        "PENDING", 0,
                        "PROCESSING", 0,
                        "COMPLETED", 0,
                        "FAILED", 0
                )
        );
    }
}
