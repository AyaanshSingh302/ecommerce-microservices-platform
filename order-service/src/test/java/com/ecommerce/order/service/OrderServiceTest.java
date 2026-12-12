package com.ecommerce.order.service;

import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.PaymentCompletedEvent;
import com.ecommerce.order.client.InventoryClient;
import com.ecommerce.order.dto.CreateOrderRequest;
import com.ecommerce.order.dto.OrderResponse;
import com.ecommerce.order.entity.Order;
import com.ecommerce.order.entity.OrderStatus;
import com.ecommerce.order.entity.OutboxEvent;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.repository.OutboxEventRepository;
import com.ecommerce.order.repository.ProcessedEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OutboxEventRepository outboxRepository;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private InventoryClient inventoryClient;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        orderService = new OrderService(
                orderRepository,
                outboxRepository,
                processedEventRepository,
                inventoryClient,
                mapper
        );
    }

    @Test
    void createOrder_persistsOrderAndOutboxEvent() {
        when(orderRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty());
        when(inventoryClient.getSkuStock("SKU-1")).thenReturn(Optional.of(
                new InventoryClient.InventoryLookup("SKU-1", "Widget", 10, new BigDecimal("50.00"))
        ));

        CreateOrderRequest request = new CreateOrderRequest(
                "cust-1",
                "cust@example.com",
                "usd",
                List.of(new CreateOrderRequest.OrderLineRequest("SKU-1", 2, new BigDecimal("50.00")))
        );

        OrderResponse response = orderService.createOrder(request, "key-1", UUID.randomUUID());

        assertThat(response.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.totalAmount()).isEqualByComparingTo("100.00");
        assertThat(response.currency()).isEqualTo("USD");

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getTopic()).isEqualTo(KafkaTopics.ORDER_CREATED);
    }

    @Test
    void handlePaymentCompleted_confirmsOrderAndEmitsCompletionEvent() {
        UUID orderId = UUID.randomUUID();
        Order order = new Order(orderId, null, UUID.randomUUID(), "cust-1", "cust@example.com",
                new BigDecimal("100.00"), "USD");
        order.markInventoryReserved();

        when(processedEventRepository.existsById(any())).thenReturn(false);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        PaymentCompletedEvent event = new PaymentCompletedEvent(
                UUID.randomUUID(),
                order.getCorrelationId(),
                orderId,
                UUID.randomUUID(),
                "cust-1",
                "cust@example.com",
                new BigDecimal("100.00"),
                "USD",
                "TX-1234",
                Instant.now()
        );

        orderService.handlePaymentCompleted(event);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getTopic()).isEqualTo(KafkaTopics.ORDER_COMPLETED);
    }
}
