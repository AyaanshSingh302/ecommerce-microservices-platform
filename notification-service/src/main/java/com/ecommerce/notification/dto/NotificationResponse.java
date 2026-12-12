package com.ecommerce.notification.dto;

import com.ecommerce.notification.entity.NotificationRecord;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        UUID orderId,
        String customerId,
        String recipientEmail,
        String channel,
        String notificationType,
        String subject,
        String body,
        String status,
        Instant createdAt
) {
    public static NotificationResponse from(NotificationRecord record) {
        return new NotificationResponse(
                record.getId(),
                record.getOrderId(),
                record.getCustomerId(),
                record.getRecipientEmail(),
                record.getChannel(),
                record.getNotificationType(),
                record.getSubject(),
                record.getBody(),
                record.getStatus(),
                record.getCreatedAt()
        );
    }
}
