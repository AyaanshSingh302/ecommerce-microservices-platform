package com.ecommerce.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Emitted by order-service when an order is cancelled (by Saga failure or user request).
 */
public record OrderCancelledEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        String customerId,
        String customerEmail,
        String reason,
        Instant occurredAt
) {
}
