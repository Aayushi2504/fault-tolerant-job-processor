# Fault-Tolerant Asynchronous Job Processing Platform

![CI](https://github.com/YOUR_USERNAME/fault-tolerant-job-processor/actions/workflows/ci.yml/badge.svg)

A distributed job processing system built in **Java 21 / Spring Boot**, using **AWS SQS** for async messaging and **AWS DynamoDB** for durable state tracking. Designed to mirror the reliability patterns used in production queue-based systems.

---

## Architecture

```
Client
  │
  ▼
Spring Boot API  ──────────────────────────────────────┐
  │                                                     │
  │  POST /jobs → persist PENDING → enqueue to SQS     │
  ▼                                                     │
AWS SQS (Main Queue)                                    │
  │                                                     │
  ├──▶ Worker 1 ──▶ DynamoDB (conditional write)       │
  ├──▶ Worker 2 ──▶ DynamoDB (conditional write)       │
  │                     │                              │
  │              PENDING → PROCESSING                   │
  │              PROCESSING → COMPLETED / FAILED        │
  │                                                     │
  └──▶ (after 3 failures) ──▶ Dead Letter Queue (DLQ)  │
                                                        │
GET /jobs/{id}  ◀──────────────────────────────────────┘
GET /jobs/stats
```

**Job lifecycle states:**
```
PENDING → PROCESSING → COMPLETED
                     ↘ FAILED (→ DLQ after 3 retries)
```

---

## Design Decisions

These are the architectural choices that shaped this system. Each one reflects a real tradeoff.

### 1. Why SQS instead of direct API-to-worker calls?

Direct calls couple the API to the worker — if the worker is slow or down, the API blocks or fails. SQS decouples them completely:
- The API returns `202 Accepted` immediately after enqueuing
- Workers scale independently from the API layer
- Messages are durable — if a worker crashes mid-process, SQS redelivers the message

### 2. Why DynamoDB instead of PostgreSQL?

The access pattern is purely key-based (`jobId` lookups — no joins, no complex queries). DynamoDB is optimized for exactly this. More importantly, DynamoDB's **conditional writes** are the mechanism that makes idempotency possible without distributed locks or transactions.

### 3. Why is idempotency required?

SQS guarantees **at-least-once delivery** — the same message can arrive more than once, especially during retries or network hiccups. Without idempotency, a job could execute twice.

The fix: before processing, a worker performs a DynamoDB conditional write that only transitions a job from `PENDING → PROCESSING` if the current status is still `PENDING`. If the condition fails, another worker already claimed it — the duplicate is silently dropped.

```java
// Only proceeds if status is currently PENDING
Expression condition = Expression.builder()
    .expression("#s = :pending")
    .expressionNames(Map.of("#s", "status"))
    .expressionValues(Map.of(":pending", AttributeValue.builder().s("PENDING").build()))
    .build();
```

This gives **exactly-once processing semantics** from the application's perspective, without any locking infrastructure.

### 4. Why exponential backoff for retries?

Retrying immediately after a failure risks a **retry storm** — many workers hammering a degraded downstream service simultaneously. Exponential backoff (5s → 25s → 125s) spreads the load and gives the system time to recover before the next attempt.

### 5. Why a Dead Letter Queue?

Without a DLQ, a "poison pill" message — one that always causes the worker to crash — would loop forever, blocking healthy jobs and consuming resources. After 3 failures, messages are routed to the DLQ where they can be inspected and replayed manually. This prevents one bad job from affecting the entire queue.

---

## API Reference

### Submit a job
```
POST /jobs
Content-Type: application/json

{
  "jobType": "CSV_PROCESSING",
  "payload": "{\"fileKey\": \"uploads/data.csv\"}"
}
```
Response `202 Accepted`:
```json
{
  "jobId": "a3f1c2d4-...",
  "status": "PENDING",
  "jobType": "CSV_PROCESSING",
  "createdAt": "2024-01-15T10:30:00Z"
}
```

### Get job status
```
GET /jobs/{jobId}
```

### Operational metrics
```
GET /jobs/stats
```
Response:
```json
{
  "completed": 1050,
  "failed": 12,
  "pending": 3,
  "averageLatencyMs": 430
}
```

---

## Running Locally

**Prerequisites:** Java 21, Maven, Docker

### 1. Start LocalStack (emulates SQS + DynamoDB locally)
```bash
docker-compose up -d
```
This automatically creates the SQS queue, DLQ, and DynamoDB table via the init script.

### 2. Start the application
```bash
mvn spring-boot:run
```

### 3. Submit a test job
```bash
curl -X POST http://localhost:8080/jobs \
  -H "Content-Type: application/json" \
  -d '{"jobType": "CSV_PROCESSING", "payload": "{\"fileKey\": \"test.csv\"}"}'
```

### 4. Check job status
```bash
curl http://localhost:8080/jobs/{jobId}
```

---

## Running Tests

```bash
mvn test
```

Integration tests use **Testcontainers** — they spin up a real LocalStack instance in Docker automatically. No AWS account or manual setup needed.

**Test scenarios covered:**
- Happy path: job submitted → worker processes → status = `COMPLETED`
- Idempotency: same SQS message delivered twice → processed exactly once
- Retry logic: worker fails → `retryCount` increments → backoff delay applied
- DLQ routing: 3 consecutive failures → status = `FAILED` → message in DLQ

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.2 |
| Messaging | AWS SQS |
| Database | AWS DynamoDB |
| Testing | JUnit 5, Testcontainers, LocalStack |
| CI | GitHub Actions |
| Local dev | Docker, LocalStack |

---

## Project Structure

```
src/
├── main/java/com/jobprocessor/
│   ├── api/            # REST controllers (POST /jobs, GET /jobs/{id}, GET /jobs/stats)
│   ├── model/          # Job entity, JobStatus enum, request DTOs
│   ├── service/        # JobService (submission), WorkerService (processing + retry)
│   ├── repository/     # DynamoDB access + conditional writes
│   └── config/         # AWS client configuration
└── test/java/com/jobprocessor/
    └── integration/    # LocalStack-powered end-to-end tests
```
