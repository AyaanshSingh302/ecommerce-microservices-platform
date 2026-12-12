package com.ecommerce.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Emitted by inventory-service when previously reserved stock is released during Saga compensation.
 */
public record InventoryReleasedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        UUID reservationId,
        String reason,
        Instant occurredAt
) {
}
