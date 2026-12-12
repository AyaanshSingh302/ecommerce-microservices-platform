package com.ecommerce.order.service;

import com.ecommerce.events.InventoryReservationFailedEvent;
import com.ecommerce.events.InventoryReservedEvent;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderCancelledEvent;
import com.ecommerce.events.OrderCompletedEvent;
import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.events.PaymentCompletedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.order.client.InventoryClient;
import com.ecommerce.order.config.RedisCacheConfig;
import com.ecommerce.order.dto.CreateOrderRequest;
import com.ecommerce.order.dto.OrderResponse;
import com.ecommerce.order.entity.Order;
import com.ecommerce.order.entity.OrderItem;
import com.ecommerce.order.entity.OrderStatus;
import com.ecommerce.order.entity.OutboxEvent;
import com.ecommerce.order.entity.ProcessedEvent;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.repository.OutboxEventRepository;
import com.ecommerce.order.repository.ProcessedEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Order application service managing idempotent order creation, outbox recording, and Saga transitions.
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final InventoryClient inventoryClient;
    private final ObjectMapper objectMapper;

    public OrderService(
            OrderRepository orderRepository,
            OutboxEventRepository outboxRepository,
            ProcessedEventRepository processedEventRepository,
            InventoryClient inventoryClient,
            ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
        this.processedEventRepository = processedEventRepository;
        this.inventoryClient = inventoryClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey, UUID correlationId) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = orderRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return OrderResponse.from(existing.get());
            }
        }

        // Fast pre-check via Eureka + OpenFeign + Resilience4j CircuitBreaker when available.
        for (CreateOrderRequest.OrderLineRequest line : request.items()) {
            inventoryClient.getSkuStock(line.sku()).ifPresent(stock -> {
                if (stock.availableQuantity() < line.quantity()) {
                    throw new IllegalStateException("Insufficient stock for SKU " + line.sku());
                }
            });
        }

        BigDecimal total = request.items().stream()
                .map(line -> line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        UUID orderId = UUID.randomUUID();
        UUID effectiveCorrelation = correlationId != null ? correlationId : UUID.randomUUID();
        Order order = new Order(
                orderId,
                (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey,
                effectiveCorrelation,
                request.customerId(),
                request.customerEmail(),
                total,
                request.currency().toUpperCase()
        );

        List<OrderCreatedEvent.OrderItemPayload> eventItems = request.items().stream()
                .map(line -> {
                    order.addItem(new OrderItem(UUID.randomUUID(), line.sku(), line.quantity(), line.unitPrice()));
                    return new OrderCreatedEvent.OrderItemPayload(line.sku(), line.quantity(), line.unitPrice());
                })
                .toList();

        orderRepository.save(order);

        OrderCreatedEvent createdEvent = new OrderCreatedEvent(
                UUID.randomUUID(),
                effectiveCorrelation,
                order.getId(),
                order.getCustomerId(),
                order.getCustomerEmail(),
                eventItems,
                order.getTotalAmount(),
                order.getCurrency(),
                Instant.now()
        );
        enqueueOutbox(order.getId(), KafkaTopics.ORDER_CREATED, createdEvent);

        log.info("Created order {} (correlationId={})", order.getId(), effectiveCorrelation);
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = RedisCacheConfig.ORDER_BY_ID_CACHE, key = "#orderId")
    public OrderResponse getOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + orderId));
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getOrdersByCustomer(String customerId) {
        return orderRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(OrderResponse::from)
                .toList();
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.ORDER_BY_ID_CACHE, key = "#orderId")
    public OrderResponse cancelOrder(UUID orderId, String reason) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + orderId));
        if (order.getStatus() == OrderStatus.CONFIRMED) {
            throw new IllegalStateException("Cannot cancel an already confirmed order: " + orderId);
        }
        order.markCancelled(reason);
        orderRepository.save(order);

        OrderCancelledEvent cancelledEvent = new OrderCancelledEvent(
                UUID.randomUUID(),
                order.getCorrelationId(),
                order.getId(),
                order.getCustomerId(),
                order.getCustomerEmail(),
                reason,
                Instant.now()
        );
        enqueueOutbox(order.getId(), KafkaTopics.ORDER_CANCELLED, cancelledEvent);
        return OrderResponse.from(order);
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.ORDER_BY_ID_CACHE, key = "#event.orderId()")
    public void handleInventoryReserved(InventoryReservedEvent event) {
        if (!recordIfNew(event.eventId(), "InventoryReservedEvent")) {
            return;
        }
        orderRepository.findById(event.orderId()).ifPresent(order -> {
            order.markInventoryReserved();
            orderRepository.save(order);
            log.info("Order {} transitioned to INVENTORY_RESERVED", order.getId());
        });
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.ORDER_BY_ID_CACHE, key = "#event.orderId()")
    public void handleInventoryFailed(InventoryReservationFailedEvent event) {
        if (!recordIfNew(event.eventId(), "InventoryReservationFailedEvent")) {
            return;
        }
        orderRepository.findById(event.orderId()).ifPresent(order -> {
            order.markCancelled(event.reason());
            orderRepository.save(order);
            enqueueOutbox(order.getId(), KafkaTopics.ORDER_CANCELLED, new OrderCancelledEvent(
                    UUID.randomUUID(),
                    order.getCorrelationId(),
                    order.getId(),
                    order.getCustomerId(),
                    order.getCustomerEmail(),
                    event.reason(),
                    Instant.now()
            ));
            log.info("Order {} cancelled due to inventory failure", order.getId());
        });
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.ORDER_BY_ID_CACHE, key = "#event.orderId()")
    public void handlePaymentCompleted(PaymentCompletedEvent event) {
        if (!recordIfNew(event.eventId(), "PaymentCompletedEvent")) {
            return;
        }
        orderRepository.findById(event.orderId()).ifPresent(order -> {
            order.markConfirmed();
            orderRepository.save(order);
            enqueueOutbox(order.getId(), KafkaTopics.ORDER_COMPLETED, new OrderCompletedEvent(
                    UUID.randomUUID(),
                    order.getCorrelationId(),
                    order.getId(),
                    order.getCustomerId(),
                    order.getCustomerEmail(),
                    order.getTotalAmount(),
                    order.getCurrency(),
                    Instant.now()
            ));
            log.info("Order {} confirmed after payment {}", order.getId(), event.paymentId());
        });
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.ORDER_BY_ID_CACHE, key = "#event.orderId()")
    public void handlePaymentFailed(PaymentFailedEvent event) {
        if (!recordIfNew(event.eventId(), "PaymentFailedEvent")) {
            return;
        }
        orderRepository.findById(event.orderId()).ifPresent(order -> {
            order.markCancelled(event.reason());
            orderRepository.save(order);
            enqueueOutbox(order.getId(), KafkaTopics.ORDER_CANCELLED, new OrderCancelledEvent(
                    UUID.randomUUID(),
                    order.getCorrelationId(),
                    order.getId(),
                    order.getCustomerId(),
                    order.getCustomerEmail(),
                    event.reason(),
                    Instant.now()
            ));
            log.info("Order {} cancelled after payment failure: {}", order.getId(), event.reason());
        });
    }

    private boolean recordIfNew(UUID eventId, String eventType) {
        if (processedEventRepository.existsById(eventId)) {
            return false;
        }
        processedEventRepository.save(new ProcessedEvent(eventId, eventType));
        return true;
    }

    private void enqueueOutbox(UUID orderId, String topic, Object event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            outboxRepository.save(new OutboxEvent(
                    UUID.randomUUID(),
                    "Order",
                    orderId.toString(),
                    topic,
                    event.getClass().getName(),
                    payload
            ));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize outbox event for order " + orderId, ex);
        }
    }
}
