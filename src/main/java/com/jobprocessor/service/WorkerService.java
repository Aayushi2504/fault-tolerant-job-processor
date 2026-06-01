package com.jobprocessor.service;

import com.jobprocessor.model.Job;
import com.jobprocessor.model.JobStatus;
import com.jobprocessor.repository.JobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkerService {

    private static final int MAX_RETRIES = 3;

    // Exponential backoff delays in seconds: retry 1 → 5s, retry 2 → 25s, retry 3 → 125s
    private static final int[] BACKOFF_SECONDS = {5, 25, 125};

    private final JobRepository jobRepository;
    private final SqsClient sqsClient;

    @Value("${aws.sqs.queue-url}")
    private String queueUrl;

    @Value("${aws.sqs.dlq-url}")
    private String dlqUrl;

    /**
     * Poll SQS every 5 seconds. In production, replace with SQS long-polling
     * or an @SqsListener if using Spring Cloud AWS.
     */
    @Scheduled(fixedDelay = 5000)
    public void poll() {
        List<Message> messages = sqsClient.receiveMessage(
                ReceiveMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .maxNumberOfMessages(10)
                        .waitTimeSeconds(20)  // long polling — reduces empty receives
                        .build()
        ).messages();

        for (Message message : messages) {
            processMessage(message);
        }
    }

    private void processMessage(Message message) {
        String jobId = message.body();

        // --- IDEMPOTENCY CHECK ---
        // DynamoDB conditional write: only proceeds if job is still PENDING.
        // If SQS redelivers this message (at-least-once), claimJob returns false
        // and we skip processing entirely — zero duplicate execution.
        boolean claimed = jobRepository.claimJob(jobId);
        if (!claimed) {
            log.info("Job {} already processed — deleting duplicate message", jobId);
            deleteMessage(message);
            return;
        }

        try {
            Job job = jobRepository.findById(jobId)
                    .orElseThrow(() -> new RuntimeException("Job not found: " + jobId));

            // Dispatch to actual processing logic by job type
            executeJob(job);

            jobRepository.updateStatus(jobId, JobStatus.COMPLETED);
            log.info("Job {} completed successfully", jobId);
            deleteMessage(message);

        } catch (Exception e) {
            log.error("Job {} failed: {}", jobId, e.getMessage());
            handleFailure(jobId, message);
        }
    }

    /**
     * Dispatch processing by job type. Add cases here as you implement job types.
     */
    private void executeJob(Job job) throws Exception {
        switch (job.getJobType()) {
            case "CSV_PROCESSING" -> processCsv(job);
            case "REPORT_GENERATION" -> generateReport(job);
            default -> throw new IllegalArgumentException("Unknown job type: " + job.getJobType());
        }
    }

    // --- Stub implementations — replace with real logic ---

    private void processCsv(Job job) throws Exception {
        log.info("Processing CSV job {}: {}", job.getJobId(), job.getPayload());
        // TODO: implement CSV processing logic
    }

    private void generateReport(Job job) throws Exception {
        log.info("Generating report for job {}: {}", job.getJobId(), job.getPayload());
        // TODO: implement report generation logic
    }

    // --- Retry + DLQ logic ---

    private void handleFailure(String jobId, Message message) {
        Job job = jobRepository.findById(jobId).orElse(null);
        if (job == null) return;

        int retryCount = job.getRetryCount();

        if (retryCount < MAX_RETRIES) {
            int delaySeconds = BACKOFF_SECONDS[retryCount];
            log.warn("Job {} failed — retry {} of {}, backing off {}s",
                    jobId, retryCount + 1, MAX_RETRIES, delaySeconds);

            jobRepository.incrementRetryCount(jobId, retryCount);

            // Re-enqueue with delay for exponential backoff
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(jobId)
                    .delaySeconds(delaySeconds)
                    .build());

        } else {
            // Exhausted retries — route to DLQ
            log.error("Job {} exhausted {} retries — routing to DLQ", jobId, MAX_RETRIES);
            jobRepository.updateStatus(jobId, JobStatus.FAILED);

            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(dlqUrl)
                    .messageBody(jobId)
                    .build());
        }

        deleteMessage(message);
    }

    private void deleteMessage(Message message) {
        sqsClient.deleteMessage(DeleteMessageRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(message.receiptHandle())
                .build());
    }
}
