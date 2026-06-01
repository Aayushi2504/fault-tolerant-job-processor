package com.jobprocessor.repository;

import com.jobprocessor.model.Job;
import com.jobprocessor.model.JobStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.UpdateItemEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Repository
@RequiredArgsConstructor
public class JobRepository {

    private final DynamoDbEnhancedClient enhancedClient;

    @Value("${aws.dynamodb.table:jobs}")
    private String tableName;

    private DynamoDbTable<Job> table() {
        return enhancedClient.table(tableName, TableSchema.fromBean(Job.class));
    }

    public void save(Job job) {
        table().putItem(job);
    }

    public Optional<Job> findById(String jobId) {
        Job job = table().getItem(Key.builder().partitionValue(jobId).build());
        return Optional.ofNullable(job);
    }

    /**
     * Idempotent claim: atomically transition PENDING → PROCESSING.
     * Uses a DynamoDB conditional write so only one worker can claim a job,
     * even if SQS delivers the same message multiple times (at-least-once delivery).
     *
     * @return true if this worker successfully claimed the job, false if already claimed
     */
    public boolean claimJob(String jobId) {
        try {
            Job update = Job.builder()
                    .jobId(jobId)
                    .status(JobStatus.PROCESSING.name())
                    .updatedAt(Instant.now().toString())
                    .build();

            // Condition: only update if current status is PENDING
            Expression condition = Expression.builder()
                    .expression("#s = :pending")
                    .expressionNames(Map.of("#s", "status"))
                    .expressionValues(Map.of(":pending",
                            AttributeValue.builder().s(JobStatus.PENDING.name()).build()))
                    .build();

            table().updateItem(UpdateItemEnhancedRequest.builder(Job.class)
                    .item(update)
                    .conditionExpression(condition)
                    .build());

            return true;

        } catch (ConditionalCheckFailedException e) {
            log.info("Job {} already claimed or completed — skipping (idempotent)", jobId);
            return false;
        }
    }

    public void updateStatus(String jobId, JobStatus status) {
        Job update = Job.builder()
                .jobId(jobId)
                .status(status.name())
                .updatedAt(Instant.now().toString())
                .build();

        table().updateItem(update);
    }

    public void incrementRetryCount(String jobId, int currentRetryCount) {
        Job update = Job.builder()
                .jobId(jobId)
                .retryCount(currentRetryCount + 1)
                .status(JobStatus.PENDING.name())
                .updatedAt(Instant.now().toString())
                .build();

        table().updateItem(update);
    }
}
