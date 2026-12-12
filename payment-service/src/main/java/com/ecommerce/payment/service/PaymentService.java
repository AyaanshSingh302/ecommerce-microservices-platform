package com.ecommerce.payment.service;

import com.ecommerce.events.InventoryReservedEvent;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.PaymentCompletedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.payment.config.RedisCacheConfig;
import com.ecommerce.payment.dto.PaymentResponse;
import com.ecommerce.payment.entity.Payment;
import com.ecommerce.payment.entity.PaymentStatus;
import com.ecommerce.payment.entity.ProcessedEvent;
import com.ecommerce.payment.repository.PaymentRepository;
import com.ecommerce.payment.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Processes order payments idempotently using Redis distributed locking, PostgreSQL ledger, and Kafka events.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final StringRedisTemplate redisTemplate;
    private final BigDecimal maxAutoApproveAmount;

    public PaymentService(
            PaymentRepository paymentRepository,
            ProcessedEventRepository processedEventRepository,
            KafkaTemplate<String, Object> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            @Value("${app.payment.max-auto-approve-amount:10000.00}") BigDecimal maxAutoApproveAmount) {
        this.paymentRepository = paymentRepository;
        this.processedEventRepository = processedEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.redisTemplate = redisTemplate;
        this.maxAutoApproveAmount = maxAutoApproveAmount;
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.PAYMENTS_BY_ORDER_CACHE, key = "#event.orderId()")
    public void processPayment(InventoryReservedEvent event) {
        if (processedEventRepository.existsById(event.eventId())) {
            log.info("Skipping duplicate InventoryReservedEvent {}", event.eventId());
            return;
        }

        String lockKey = "payment:lock:" + event.orderId();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, event.eventId().toString(), Duration.ofSeconds(30));
        if (Boolean.FALSE.equals(acquired) || paymentRepository.findByOrderId(event.orderId()).isPresent()) {
            log.info("Payment already handled or locked for order {}", event.orderId());
            return;
        }

        try {
            processedEventRepository.save(new ProcessedEvent(event.eventId(), "InventoryReservedEvent"));

            UUID paymentId = UUID.randomUUID();
            boolean approved = event.totalAmount().compareTo(BigDecimal.ZERO) > 0
                    && event.totalAmount().compareTo(maxAutoApproveAmount) <= 0;

            if (approved) {
                String txRef = "TX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
                Payment payment = new Payment(
                        paymentId,
                        event.orderId(),
                        event.customerId(),
                        event.totalAmount(),
                        event.currency(),
                        PaymentStatus.COMPLETED,
                        txRef,
                        null
                );
                paymentRepository.save(payment);

                PaymentCompletedEvent completedEvent = new PaymentCompletedEvent(
                        UUID.randomUUID(),
                        event.correlationId(),
                        event.orderId(),
                        paymentId,
                        event.customerId(),
                        event.customerEmail(),
                        event.totalAmount(),
                        event.currency(),
                        txRef,
                        Instant.now()
                );
                kafkaTemplate.send(KafkaTopics.PAYMENT_COMPLETED, event.orderId().toString(), completedEvent);
                log.info("Payment {} completed for order {} (ref={})", paymentId, event.orderId(), txRef);
            } else {
                String reason = "Payment declined: amount " + event.totalAmount()
                        + " exceeds auto-approval limit " + maxAutoApproveAmount;
                Payment payment = new Payment(
                        paymentId,
                        event.orderId(),
                        event.customerId(),
                        event.totalAmount(),
                        event.currency(),
                        PaymentStatus.FAILED,
                        null,
                        reason
                );
                paymentRepository.save(payment);

                PaymentFailedEvent failedEvent = new PaymentFailedEvent(
                        UUID.randomUUID(),
                        event.correlationId(),
                        event.orderId(),
                        paymentId,
                        event.customerId(),
                        event.customerEmail(),
                        event.totalAmount(),
                        event.currency(),
                        reason,
                        Instant.now()
                );
                kafkaTemplate.send(KafkaTopics.PAYMENT_FAILED, event.orderId().toString(), failedEvent);
                log.warn("Payment {} failed for order {}: {}", paymentId, event.orderId(), reason);
            }
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    @Transactional(readOnly = true)
    @Cacheable(value = RedisCacheConfig.PAYMENTS_BY_ORDER_CACHE, key = "#orderId")
    public PaymentResponse getByOrderId(UUID orderId) {
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new NoSuchElementException("Payment not found for order: " + orderId));
        return PaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public PaymentResponse getById(UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new NoSuchElementException("Payment not found: " + paymentId));
        return PaymentResponse.from(payment);
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.PAYMENTS_BY_ORDER_CACHE, key = "#result.orderId()")
    public PaymentResponse refund(UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new NoSuchElementException("Payment not found: " + paymentId));
        payment.markRefunded();
        return PaymentResponse.from(paymentRepository.save(payment));
    }
}
