package com.ecommerce.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Emitted by inventory-service when stock reservation fails for one or more SKUs.
 */
public record InventoryReservationFailedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        String customerId,
        String customerEmail,
        String reason,
        List<String> unavailableSkus,
        Instant occurredAt
) {
}
