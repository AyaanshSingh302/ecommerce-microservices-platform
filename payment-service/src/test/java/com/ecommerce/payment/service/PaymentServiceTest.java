package com.ecommerce.payment.service;

import com.ecommerce.events.InventoryReservedEvent;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.payment.entity.Payment;
import com.ecommerce.payment.entity.PaymentStatus;
import com.ecommerce.payment.repository.PaymentRepository;
import com.ecommerce.payment.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(
                paymentRepository,
                processedEventRepository,
                kafkaTemplate,
                redisTemplate,
                new BigDecimal("10000.00")
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void processPayment_approvesUnderLimit() {
        UUID orderId = UUID.randomUUID();
        when(processedEventRepository.existsById(any())).thenReturn(false);
        when(valueOperations.setIfAbsent(eq("payment:lock:" + orderId), any(), any(Duration.class))).thenReturn(true);
        when(paymentRepository.findByOrderId(orderId)).thenReturn(Optional.empty());

        InventoryReservedEvent event = new InventoryReservedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                "cust-1",
                "cust@example.com",
                List.of(new InventoryReservedEvent.ReservedItem("SKU-1", 1)),
                new BigDecimal("500.00"),
                "USD",
                Instant.now()
        );

        paymentService.processPayment(event);

        ArgumentCaptor<Payment> paymentCaptor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(paymentCaptor.capture());
        assertThat(paymentCaptor.getValue().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        verify(kafkaTemplate).send(eq(KafkaTopics.PAYMENT_COMPLETED), eq(orderId.toString()), any());
        verify(redisTemplate).delete("payment:lock:" + orderId);
    }

    @Test
    void processPayment_declinesAboveLimit() {
        UUID orderId = UUID.randomUUID();
        when(processedEventRepository.existsById(any())).thenReturn(false);
        when(valueOperations.setIfAbsent(eq("payment:lock:" + orderId), any(), any(Duration.class))).thenReturn(true);
        when(paymentRepository.findByOrderId(orderId)).thenReturn(Optional.empty());

        InventoryReservedEvent event = new InventoryReservedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                "cust-1",
                "cust@example.com",
                List.of(new InventoryReservedEvent.ReservedItem("SKU-1", 5)),
                new BigDecimal("12495.00"),
                "USD",
                Instant.now()
        );

        paymentService.processPayment(event);

        ArgumentCaptor<Payment> paymentCaptor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(paymentCaptor.capture());
        assertThat(paymentCaptor.getValue().getStatus()).isEqualTo(PaymentStatus.FAILED);
        verify(kafkaTemplate).send(eq(KafkaTopics.PAYMENT_FAILED), eq(orderId.toString()), any());
    }
}
