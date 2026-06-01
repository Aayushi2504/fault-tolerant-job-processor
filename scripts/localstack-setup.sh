#!/bin/bash
# Runs automatically when LocalStack starts (via init hook)
# Creates the SQS queues and DynamoDB table needed for local development

echo "Setting up LocalStack resources..."

# Create main job queue
awslocal sqs create-queue \
  --queue-name jobs-queue \
  --attributes '{"VisibilityTimeout":"30","MessageRetentionPeriod":"86400"}'

# Create dead-letter queue
awslocal sqs create-queue \
  --queue-name jobs-dlq

# Create DynamoDB jobs table
awslocal dynamodb create-table \
  --table-name jobs \
  --attribute-definitions AttributeName=jobId,AttributeType=S \
  --key-schema AttributeName=jobId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

echo "LocalStack setup complete."
echo "  SQS queue:  http://localhost:4566/000000000000/jobs-queue"
echo "  SQS DLQ:    http://localhost:4566/000000000000/jobs-dlq"
echo "  DynamoDB:   jobs table"
