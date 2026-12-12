# Distributed E-Commerce Microservices Platform

A production-structured, event-driven e-commerce microservices platform built with **Spring Boot 3.3**, **Spring Cloud 2023.0**, **Apache Kafka (KRaft)**, **PostgreSQL 16**, and **Redis 7**. It demonstrates database-per-service isolation, Saga choreography with compensating transactions, the Transactional Outbox pattern, distributed caching and locking, API Gateway rate limiting, circuit breaking, and end-to-end distributed tracing.

---

## Core Capabilities

- **Event-Driven Saga Choreography & Compensation**: Asynchronous order fulfillment coordinated across `order-service`, `inventory-service`, and `payment-service` via Apache Kafka, with automatic compensating stock release (`inventory.released`) and order cancellation (`order.cancelled`) if inventory is unavailable or payment fails.
- **Transactional Outbox Pattern**: `order-service` atomically persists order state mutations and domain events (`outbox_events`) within the same PostgreSQL transaction, relayed reliably to Kafka by `OutboxPublisher` (`@Scheduled`).
- **End-to-End Idempotency**:
  - HTTP `Idempotency-Key` header support on `POST /api/v1/orders` backed by a unique database constraint.
  - `processed_events` deduplication tables in `inventory-service`, `order-service`, `payment-service`, and `notification-service` to guarantee at-most-once event side effects.
  - Redis distributed lock (`payment:lock:{orderId}`) in `payment-service` to prevent concurrent duplicate charges.
- **Optimistic Concurrency Control**: `@Version` optimistic locking on `InventoryItem` entities prevents overselling under concurrent order requests.
- **Redis Caching & Rate Limiting**:
  - JSON-serialized read-through caching (`RedisCacheManager`) with configurable TTLs and targeted eviction on state changes (`inventory:sku`, `orders:id`, `payments:order`, `notifications:order`).
  - Distributed token-bucket rate limiting at `api-gateway` keyed by `X-Customer-Id` header or client IP.
- **Resilience & Fault Tolerance**:
  - Resilience4j `@CircuitBreaker` and `@Retry` on both API Gateway routes (with `/fallback/{service}` handlers) and `order-service` OpenFeign calls (`InventoryClient`).
  - Kafka `DefaultErrorHandler` with `DeadLetterPublishingRecoverer` and `FixedBackOff(1000L, 2L)` to route poison messages to Dead-Letter Topics (`.DLT`).
- **Centralized Configuration & Service Discovery**: Netflix Eureka (`discovery-server`) + Spring Cloud Config Server (`config-server` using the `native` profile).
- **Observability & Distributed Tracing**: `X-Correlation-Id` global gateway propagation, Spring Boot Actuator health/metrics endpoints, and Micrometer Tracing + Brave exporting spans to Zipkin.
- **Database Schema Versioning**: Independent PostgreSQL databases (`inventory_db`, `order_db`, `payment_db`, `notification_db`) managed by Flyway migrations (`V1__init_*.sql`, `V2__seed_inventory.sql`).

---

## Core Technologies Used

| Category | Technology | Version / Details |
| --- | --- | --- |
| **Language & Runtime** | Java | Java 17 (LTS) |
| **Application Framework** | Spring Boot | `3.3.4` |
| **Microservices Stack** | Spring Cloud | `2023.0.3` (Gateway, Netflix Eureka, Config, OpenFeign, CircuitBreaker) |
| **Fault Tolerance** | Resilience4j | `2.2.0` (Circuit Breaker, Retry, Time Limiter) |
| **Event Streaming** | Apache Kafka | `3.7.0` (KRaft mode, zero Zookeeper) + Spring Kafka + Kafka UI |
| **Relational Database** | PostgreSQL | `16-alpine` (database-per-service) |
| **Schema Migrations** | Flyway | `flyway-core` + `flyway-database-postgresql` |
| **Cache & Locking** | Redis | `7-alpine` (Spring Cache, `StringRedisTemplate`, Reactive Rate Limiter) |
| **Observability** | Micrometer & Zipkin | Micrometer Tracing Bridge Brave + OpenZipkin |
| **Build & Containerization** | Apache Maven & Docker | Multi-module Maven build + multi-stage `Dockerfile` + Docker Compose |
| **Testing** | JUnit 5, Mockito, Testcontainers | `spring-boot-starter-test`, `spring-kafka-test`, Testcontainers `1.20.2` |

---

## Architecture

```mermaid
flowchart LR
    Client --> GW["API Gateway (:8080)\nRate Limiter + Circuit Breaker + Correlation ID"]
    GW --> INV["Inventory Service (:8081)"]
    GW --> ORD["Order Service (:8082)"]
    GW --> PAY["Payment Service (:8083)"]
    GW --> NOT["Notification Service (:8084)"]

    ORD -- "OpenFeign + Resilience4j" --> INV
    INV <--> PG1[("PostgreSQL\ninventory_db")]
    ORD <--> PG2[("PostgreSQL\norder_db")]
    PAY <--> PG3[("PostgreSQL\npayment_db")]
    NOT <--> PG4[("PostgreSQL\nnotification_db")]

    GW & INV & ORD & PAY & NOT <--> REDIS[("Redis 7\nCache + Rate Limit + Locks")]
    ORD & INV & PAY & NOT <--> KAFKA[("Apache Kafka (KRaft)\nSaga Event Bus")]
    DISC["Eureka Discovery (:8761)"] --- GW & INV & ORD & PAY & NOT
    CONF["Config Server (:8888)"] --- GW & INV & ORD & PAY & NOT
    ZIP["Zipkin (:9411)"] --- GW & INV & ORD & PAY & NOT
```

### Saga Choreography Flow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant O as Order Service
    participant K as Kafka
    participant I as Inventory Service
    participant P as Payment Service
    participant N as Notification Service

    C->>O: POST /api/v1/orders (Idempotency-Key)
    O->>O: Save Order (PENDING) + OutboxEvent
    O-->>C: 202 Accepted
    O->>K: order.created
    K->>N: order.created (Email: ORDER_RECEIVED)
    K->>I: order.created
    alt Stock Available
        I->>I: Reserve SKU (@Version) + Evict Redis Cache
        I->>K: inventory.reserved
        K->>O: inventory.reserved (Order -> INVENTORY_RESERVED)
        K->>P: inventory.reserved
        alt Payment Approved (<= $10,000)
            P->>P: Redis Lock + Save Payment (COMPLETED)
            P->>K: payment.completed
            K->>O: payment.completed (Order -> CONFIRMED)
            K->>N: payment.completed (Email: PAYMENT_RECEIPT)
            O->>K: order.completed
            K->>N: order.completed (Email: ORDER_CONFIRMED)
        else Payment Declined (> $10,000)
            P->>P: Save Payment (FAILED)
            P->>K: payment.failed
            K->>I: payment.failed (Release Reserved Stock)
            I->>K: inventory.released
            K->>O: payment.failed (Order -> CANCELLED)
            O->>K: order.cancelled
            K->>N: payment.failed / order.cancelled
        end
    else Stock Unavailable
        I->>K: inventory.failed
        K->>O: inventory.failed (Order -> CANCELLED)
        O->>K: order.cancelled
        K->>N: inventory.failed / order.cancelled
    end
```

---

## Project Structure

```text
ecommerce-microservices-platform/
├── pom.xml                                  # Parent Maven POM & dependency management
├── Dockerfile                               # Parameterized multi-stage build for all services
├── docker-compose.yml                       # Full local stack (Infra + 7 Spring Boot services)
├── .gitignore
├── infra/
│   └── postgres/
│       └── init-databases.sql               # Provisions inventory_db, order_db, payment_db, notification_db
├── common-events/                           # Shared versioned Kafka event contracts & topic constants
│   ├── pom.xml
│   └── src/main/java/com/ecommerce/events/
│       ├── KafkaTopics.java
│       ├── OrderCreatedEvent.java
│       ├── OrderCompletedEvent.java
│       ├── OrderCancelledEvent.java
│       ├── InventoryReservedEvent.java
│       ├── InventoryReservationFailedEvent.java
│       ├── InventoryReleasedEvent.java
│       ├── PaymentCompletedEvent.java
│       └── PaymentFailedEvent.java
├── discovery-server/                        # Netflix Eureka Registry (:8761)
├── config-server/                           # Spring Cloud Config Server (:8888)
│   └── src/main/resources/config/           # Centralized YAML profiles (application, inventory, order, payment, notification)
├── api-gateway/                             # Spring Cloud Gateway (:8080)
│   └── src/main/java/com/ecommerce/gateway/
│       ├── config/RateLimiterConfig.java
│       ├── controller/FallbackController.java
│       └── filter/CorrelationIdFilter.java
├── inventory-service/                       # Stock catalog & Saga reservations (:8081)
│   └── src/main/resources/db/migration/
│       ├── V1__init_inventory.sql
│       └── V2__seed_inventory.sql           # Pre-seeded SKUs for immediate testing
├── order-service/                           # Order lifecycle, Transactional Outbox & Feign client (:8082)
│   └── src/main/resources/db/migration/
│       └── V1__init_orders.sql
├── payment-service/                         # Payment authorization, Redis lock & refunds (:8083)
│   └── src/main/resources/db/migration/
│       └── V1__init_payments.sql
└── notification-service/                    # Event-driven notification dispatch & audit log (:8084)
    └── src/main/resources/db/migration/
        └── V1__init_notifications.sql
```

---

## Prerequisites

- **Docker & Docker Compose** (recommended for running the full distributed stack)
- **Java 17+** (for building/running services locally without Docker)
- **Apache Maven 3.9+** (for local builds and running unit tests)

---

## Installation & Setup

### Option 1: Run the Full Platform with Docker Compose (Recommended)

1. **Clone the repository:**
   ```bash
   git clone https://github.com/AyaanshSingh302/ecommerce-microservices-platform.git
   cd ecommerce-microservices-platform
   ```

2. **Build and start all containers (PostgreSQL, Redis, Kafka, Zipkin, Kafka UI, and all 7 Spring Boot services):**
   ```bash
   docker compose up --build -d
   ```

3. **Verify service health and registration:**
   - **Eureka Dashboard:** http://localhost:8761
   - **API Gateway Health:** http://localhost:8080/actuator/health
   - **Kafka UI:** http://localhost:8090
   - **Zipkin Tracing UI:** http://localhost:9411

4. **Stop the stack (and optionally remove volumes):**
   ```bash
   docker compose down
   # To also wipe database & Redis volumes:
   docker compose down -v
   ```

### Option 2: Run Infrastructure in Docker + Services Locally via Maven

1. **Start only the backing infrastructure:**
   ```bash
   docker compose up -d postgres redis kafka kafka-ui zipkin
   ```

2. **Build all modules and run unit tests:**
   ```bash
   mvn clean test
   ```

3. **Start services in order (in separate terminals):**
   ```bash
   mvn -pl discovery-server spring-boot:run
   mvn -pl config-server spring-boot:run
   mvn -pl api-gateway spring-boot:run
   mvn -pl inventory-service spring-boot:run
   mvn -pl order-service spring-boot:run
   mvn -pl payment-service spring-boot:run
   mvn -pl notification-service spring-boot:run
   ```

---

## Service Ports & Endpoints

| Service / Tool | Port | Base URL / Purpose |
| --- | --- | --- |
| **API Gateway** | `8080` | `http://localhost:8080` — Unified entry point |
| **Inventory Service** | `8081` | `/api/v1/inventory/**` |
| **Order Service** | `8082` | `/api/v1/orders/**` |
| **Payment Service** | `8083` | `/api/v1/payments/**` |
| **Notification Service** | `8084` | `/api/v1/notifications/**` |
| **Discovery Server** | `8761` | Eureka service registry UI |
| **Config Server** | `8888` | Centralized configuration server |
| **Kafka UI** | `8090` | Inspect Kafka topics, messages, and consumer groups |
| **Zipkin** | `9411` | Distributed request & event trace visualization |
| **PostgreSQL** | `5432` | Hosts `inventory_db`, `order_db`, `payment_db`, `notification_db` |
| **Redis** | `6379` | Distributed cache, gateway rate limiter, payment locks |
| **Apache Kafka** | `9092` | KRaft event broker |

---

## REST API Reference (via API Gateway `:8080`)

### Inventory Service
- `GET /api/v1/inventory` — List all SKUs and stock counts
- `GET /api/v1/inventory/{sku}` — Get SKU details (Redis-cached under `inventory:sku`)
- `POST /api/v1/inventory` — Create or update an inventory item
- `PUT /api/v1/inventory/{sku}/restock` — Add stock to an existing SKU and update cache

### Order Service
- `POST /api/v1/orders` — Place an order (`202 Accepted`; supports `Idempotency-Key` and `X-Correlation-Id` headers)
- `GET /api/v1/orders/{orderId}` — Fetch order status and line items (Redis-cached under `orders:id`)
- `GET /api/v1/orders?customerId={id}` — List orders for a customer
- `POST /api/v1/orders/{orderId}/cancel?reason=...` — Cancel a non-confirmed order

### Payment Service
- `GET /api/v1/payments/order/{orderId}` — Get payment status by order ID (Redis-cached under `payments:order`)
- `GET /api/v1/payments/{paymentId}` — Get payment details by payment ID
- `POST /api/v1/payments/{paymentId}/refund` — Refund a completed payment

### Notification Service
- `GET /api/v1/notifications/order/{orderId}` — Get notification audit log for an order (Redis-cached under `notifications:order`)
- `GET /api/v1/notifications/customer/{customerId}` — List notifications sent to a customer

---

## Kafka Topics & Event Contracts

| Topic | Producer | Consumers | Description |
| --- | --- | --- | --- |
| `order.created` | `order-service` (Outbox) | `inventory-service`, `notification-service` | New order placed in `PENDING` state |
| `inventory.reserved` | `inventory-service` | `order-service`, `payment-service` | Stock reserved for all order items |
| `inventory.failed` | `inventory-service` | `order-service`, `notification-service` | One or more SKUs lack available stock |
| `inventory.released` | `inventory-service` | — | Reserved stock restored after payment failure |
| `payment.completed` | `payment-service` | `order-service`, `notification-service` | Payment authorized and captured |
| `payment.failed` | `payment-service` | `inventory-service`, `order-service`, `notification-service` | Payment declined; triggers Saga compensation |
| `order.completed` | `order-service` (Outbox) | `notification-service` | Order reached final `CONFIRMED` state |
| `order.cancelled` | `order-service` (Outbox) | `notification-service` | Order reached `CANCELLED` state |

> Unrecoverable consumer errors are retried with `FixedBackOff(1000ms, 2 attempts)` and then published to `<topic>.DLT` via `DeadLetterPublishingRecoverer`.

---

## End-to-End Verification Walkthrough

Seeded SKUs from `V2__seed_inventory.sql`:
- `SKU-LAPTOP-PRO-16` (`$2,499.00`, qty `50`)
- `SKU-MECH-KB-01` (`$149.99`, qty `150`)
- `SKU-USB-C-HUB` (`$229.50`, qty `80`)
- `SKU-4K-MONITOR` (`$699.00`, qty `30`)

### 1. Happy Path (Order Confirmed)
```bash
# Query seeded inventory (populates Redis cache)
curl http://localhost:8080/api/v1/inventory/SKU-LAPTOP-PRO-16

# Place an order
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: req-happy-001" \
  -H "X-Customer-Id: cust-101" \
  -d '{
    "customerId": "cust-101",
    "customerEmail": "alex@example.com",
    "currency": "USD",
    "items": [
      {"sku": "SKU-LAPTOP-PRO-16", "quantity": 1, "unitPrice": 2499.00}
    ]
  }'
```
Replace `<ORDER_ID>` with the returned `id`:
```bash
curl http://localhost:8080/api/v1/orders/<ORDER_ID>          # status: CONFIRMED
curl http://localhost:8080/api/v1/payments/order/<ORDER_ID> # status: COMPLETED
curl http://localhost:8080/api/v1/notifications/order/<ORDER_ID>
```

### 2. Compensating Saga Path (Payment Failure > `$10,000` Limit)
```bash
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: req-fail-001" \
  -d '{
    "customerId": "cust-102",
    "customerEmail": "sam@example.com",
    "currency": "USD",
    "items": [
      {"sku": "SKU-LAPTOP-PRO-16", "quantity": 5, "unitPrice": 2499.00}
    ]
  }'
```
`payment-service` declines the `$12,495.00` charge (exceeds `app.payment.max-auto-approve-amount: 10000.00`), emitting `payment.failed`. `inventory-service` releases the 5 reserved laptops back to `availableQuantity: 50`, and `order-service` marks the order `CANCELLED`.
