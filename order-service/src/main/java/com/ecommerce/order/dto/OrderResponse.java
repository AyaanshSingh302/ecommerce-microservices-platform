package com.ecommerce.order.dto;

import com.ecommerce.order.entity.Order;
import com.ecommerce.order.entity.OrderItem;
import com.ecommerce.order.entity.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        UUID correlationId,
        String customerId,
        String customerEmail,
        OrderStatus status,
        BigDecimal totalAmount,
        String currency,
        String failureReason,
        List<OrderLineResponse> items,
        Instant createdAt,
        Instant updatedAt
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getCorrelationId(),
                order.getCustomerId(),
                order.getCustomerEmail(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCurrency(),
                order.getFailureReason(),
                order.getItems().stream().map(OrderLineResponse::from).toList(),
                order.getCreatedAt(),
                order.getUpdatedAt()
        );
    }

    public record OrderLineResponse(
            String sku,
            int quantity,
            BigDecimal unitPrice
    ) {
        public static OrderLineResponse from(OrderItem item) {
            return new OrderLineResponse(item.getSku(), item.getQuantity(), item.getUnitPrice());
        }
    }
}
