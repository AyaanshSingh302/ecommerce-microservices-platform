package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Emitted by order-service when an order reaches final CONFIRMED status.
 */
public record OrderCompletedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        String customerId,
        String customerEmail,
        BigDecimal totalAmount,
        String currency,
        Instant occurredAt
) {
}
