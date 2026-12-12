package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Emitted by inventory-service once all requested line items are reserved for an order.
 */
public record InventoryReservedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        UUID reservationId,
        String customerId,
        String customerEmail,
        List<ReservedItem> items,
        BigDecimal totalAmount,
        String currency,
        Instant occurredAt
) {
    public record ReservedItem(
            String sku,
            int quantity
    ) {
    }
}
