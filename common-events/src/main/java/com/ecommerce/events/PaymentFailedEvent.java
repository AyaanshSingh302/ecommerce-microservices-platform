package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Emitted by payment-service when payment processing fails, triggering order cancellation and inventory release.
 */
public record PaymentFailedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        UUID paymentId,
        String customerId,
        String customerEmail,
        BigDecimal amount,
        String currency,
        String reason,
        Instant occurredAt
) {
}
