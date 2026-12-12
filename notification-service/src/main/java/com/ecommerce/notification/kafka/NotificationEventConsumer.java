package com.ecommerce.notification.kafka;

import com.ecommerce.events.InventoryReservationFailedEvent;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderCancelledEvent;
import com.ecommerce.events.OrderCompletedEvent;
import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.events.PaymentCompletedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.notification.service.NotificationService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Subscribes to order, inventory, and payment Kafka topics to trigger customer notifications.
 */
@Component
public class NotificationEventConsumer {

    private final NotificationService notificationService;

    public NotificationEventConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = KafkaTopics.ORDER_CREATED, groupId = "${spring.kafka.consumer.group-id}")
    public void onOrderCreated(OrderCreatedEvent event) {
        notificationService.sendEmailNotification(
                event.eventId(),
                event.orderId(),
                event.customerId(),
                event.customerEmail(),
                "ORDER_RECEIVED",
                "Order Received: " + event.orderId(),
                "We received your order totaling " + event.totalAmount() + " " + event.currency() + "."
        );
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_COMPLETED, groupId = "${spring.kafka.consumer.group-id}")
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        notificationService.sendEmailNotification(
                event.eventId(),
                event.orderId(),
                event.customerId(),
                event.customerEmail(),
                "PAYMENT_RECEIPT",
                "Payment Confirmed for Order " + event.orderId(),
                "Your payment of " + event.amount() + " " + event.currency()
                        + " succeeded (ref: " + event.transactionReference() + ")."
        );
    }

    @KafkaListener(topics = KafkaTopics.ORDER_COMPLETED, groupId = "${spring.kafka.consumer.group-id}")
    public void onOrderCompleted(OrderCompletedEvent event) {
        notificationService.sendEmailNotification(
                event.eventId(),
                event.orderId(),
                event.customerId(),
                event.customerEmail(),
                "ORDER_CONFIRMED",
                "Order Confirmed: " + event.orderId(),
                "Your order is confirmed and queued for fulfillment."
        );
    }

    @KafkaListener(topics = KafkaTopics.INVENTORY_FAILED, groupId = "${spring.kafka.consumer.group-id}")
    public void onInventoryFailed(InventoryReservationFailedEvent event) {
        notificationService.sendEmailNotification(
                event.eventId(),
                event.orderId(),
                event.customerId(),
                event.customerEmail(),
                "INVENTORY_UNAVAILABLE",
                "Item Out of Stock for Order " + event.orderId(),
                "We could not reserve items for your order: " + event.reason()
        );
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_FAILED, groupId = "${spring.kafka.consumer.group-id}")
    public void onPaymentFailed(PaymentFailedEvent event) {
        notificationService.sendEmailNotification(
                event.eventId(),
                event.orderId(),
                event.customerId(),
                event.customerEmail(),
                "PAYMENT_FAILED",
                "Payment Failed for Order " + event.orderId(),
                "Your payment of " + event.amount() + " " + event.currency()
                        + " failed: " + event.reason()
        );
    }

    @KafkaListener(topics = KafkaTopics.ORDER_CANCELLED, groupId = "${spring.kafka.consumer.group-id}")
    public void onOrderCancelled(OrderCancelledEvent event) {
        notificationService.sendEmailNotification(
                event.eventId(),
                event.orderId(),
                event.customerId(),
                event.customerEmail(),
                "ORDER_CANCELLED",
                "Order Cancelled: " + event.orderId(),
                "Your order was cancelled. Reason: " + event.reason()
        );
    }
}
