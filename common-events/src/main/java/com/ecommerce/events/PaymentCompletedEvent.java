package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Emitted by payment-service when payment authorization and capture succeed.
 */
public record PaymentCompletedEvent(
        UUID eventId,
        UUID correlationId,
        UUID orderId,
        UUID paymentId,
        String customerId,
        String customerEmail,
        BigDecimal amount,
        String currency,
        String transactionReference,
        Instant occurredAt
) {
}
