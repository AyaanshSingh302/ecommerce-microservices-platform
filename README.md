# Distributed E-Commerce Microservices Platform

An event-driven, production-structured e-commerce microservices platform built with **Spring Boot 3.3**, **Spring Cloud 2023.0**, **Apache Kafka (KRaft)**, **PostgreSQL 16**, and **Redis 7**.

## Architecture

```mermaid
flowchart LR
    Client --> GW["API Gateway (8080)\nRate Limiter + Circuit Breaker"]
    GW --> INV["Inventory Service (8081)"]
    GW --> ORD["Order Service (8082)"]
    GW --> PAY["Payment Service (8083)"]
    GW --> NOT["Notification Service (8084)"]

    ORD -- "Feign + Resilience4j" --> INV
    INV <--> PG1[("PostgreSQL: inventory_db")]
    ORD <--> PG2[("PostgreSQL: order_db")]
    PAY <--> PG3[("PostgreSQL: payment_db")]
    NOT <--> PG4[("PostgreSQL: notification_db")]

    GW & INV & ORD & PAY & NOT <--> REDIS[("Redis 7\nCache + Rate Limit + Locks")]
    ORD & INV & PAY & NOT <--> KAFKA[("Apache Kafka\nSaga Choreography")]
    DISC["Eureka Discovery (8761)"] --- GW & INV & ORD & PAY & NOT
    CONF["Config Server (8888)"] --- GW & INV & ORD & PAY & NOT
```

## Saga Choreography Flow

1. **Order Placed (`POST /api/v1/orders`)**: `order-service` persists the order in `PENDING` state and writes `OrderCreatedEvent` to `outbox_events` inside the same database transaction (`OutboxPublisher` publishes to `order.created`).
2. **Stock Reservation (`inventory-service`)**: Consumes `order.created`, checks & reserves stock using optimistic locking (`@Version`), evicts Redis SKU cache, and emits `inventory.reserved` (or `inventory.failed`).
3. **Payment Processing (`payment-service`)**: Consumes `inventory.reserved`, acquires a Redis distributed lock (`payment:lock:{orderId}`), processes payment (auto-approves up to `$10,000`), and emits `payment.completed` (or `payment.failed`).
4. **Order Completion or Compensation**:
   - **Happy path**: `order-service` consumes `payment.completed` -> transitions order to `CONFIRMED` -> emits `order.completed`.
   - **Payment failure compensation**: `inventory-service` consumes `payment.failed` -> releases reserved stock (`inventory.released`) and evicts Redis cache; `order-service` transitions order to `CANCELLED` (`order.cancelled`).
5. **Customer Notifications (`notification-service`)**: Consumes lifecycle events (`order.created`, `payment.completed`, `payment.failed`, `inventory.failed`, `order.completed`, `order.cancelled`) idempotently and stores an auditable notification log.

## Service Ports

| Service | Port | Purpose |
| --- | --- | --- |
| `api-gateway` | `8080` | Spring Cloud Gateway, Redis rate limiting, CircuitBreaker fallbacks |
| `inventory-service` | `8081` | SKU stock catalog, Redis read-through cache, Saga reservations |
| `order-service` | `8082` | Order lifecycle, Transactional Outbox, OpenFeign + Resilience4j |
| `payment-service` | `8083` | Payment processing, Redis idempotency lock, refunds |
| `notification-service` | `8084` | Event-driven notification dispatch and audit log |
| `discovery-server` | `8761` | Netflix Eureka service registry |
| `config-server` | `8888` | Spring Cloud Config Server (`native` profile) |
| `kafka-ui` | `8090` | Kafka topic & consumer group inspector |
| `zipkin` | `9411` | Distributed tracing UI |

## Running the Platform

### With Docker Compose
```bash
docker compose up --build -d
```

### Build & Unit Tests (Local Maven)
```bash
mvn test
```

## API Walkthrough (via API Gateway on `:8080`)

1. **Check seeded inventory (cached in Redis):**
   ```bash
   curl http://localhost:8080/api/v1/inventory/SKU-LAPTOP-PRO-16
   ```

2. **Place an order (happy path):**
   ```bash
   curl -X POST http://localhost:8080/api/v1/orders \
     -H "Content-Type: application/json" \
     -H "Idempotency-Key: order-req-001" \
     -d '{
       "customerId": "cust-101",
       "customerEmail": "alex@example.com",
       "currency": "USD",
       "items": [
         {"sku": "SKU-LAPTOP-PRO-16", "quantity": 1, "unitPrice": 2499.00}
       ]
     }'
   ```

3. **Check order status, payment, and notifications:**
   ```bash
   curl http://localhost:8080/api/v1/orders/<ORDER_ID>
   curl http://localhost:8080/api/v1/payments/order/<ORDER_ID>
   curl http://localhost:8080/api/v1/notifications/order/<ORDER_ID>
   ```

4. **Trigger Saga compensation (amount > `$10,000` limit):**
   ```bash
   curl -X POST http://localhost:8080/api/v1/orders \
     -H "Content-Type: application/json" \
     -d '{
       "customerId": "cust-102",
       "customerEmail": "sam@example.com",
       "currency": "USD",
       "items": [
         {"sku": "SKU-LAPTOP-PRO-16", "quantity": 5, "unitPrice": 2499.00}
       ]
     }'
   ```
   Payment declines -> `inventory-service` releases the 5 reserved laptops -> `order-service` marks the order `CANCELLED`.
