package com.ecommerce.notification.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Audit log entry for a customer notification triggered by a domain event.
 */
@Entity
@Table(name = "notifications")
public class NotificationRecord {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Column(name = "recipient_email", nullable = false)
    private String recipientEmail;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(name = "notification_type", nullable = false, length = 64)
    private String notificationType;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected NotificationRecord() {
    }

    public NotificationRecord(
            UUID id,
            UUID orderId,
            String customerId,
            String recipientEmail,
            String channel,
            String notificationType,
            String subject,
            String body,
            String status) {
        this.id = id;
        this.orderId = orderId;
        this.customerId = customerId;
        this.recipientEmail = recipientEmail;
        this.channel = channel;
        this.notificationType = notificationType;
        this.subject = subject;
        this.body = body;
        this.status = status;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getRecipientEmail() {
        return recipientEmail;
    }

    public String getChannel() {
        return channel;
    }

    public String getNotificationType() {
        return notificationType;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public String getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
