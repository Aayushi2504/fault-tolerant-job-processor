package com.jobprocessor.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@DynamoDbBean
public class Job {

    private String jobId;
    private String jobType;
    private String payload;
    private String status;       // JobStatus as string for DynamoDB
    private String createdAt;
    private String updatedAt;
    private int retryCount;

    @DynamoDbPartitionKey
    public String getJobId() {
        return jobId;
    }
}
