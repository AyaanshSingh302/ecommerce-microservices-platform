package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Emitted by order-service when a new order is persisted in PENDING state.
 */
public record OrderCreatedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        String customerId,
        String customerEmail,
        List<OrderItemPayload> items,
        BigDecimal totalAmount,
        String currency,
        Instant occurredAt
) {
    public record OrderItemPayload(
            String sku,
            int quantity,
            BigDecimal unitPrice
    ) {
    }
}
