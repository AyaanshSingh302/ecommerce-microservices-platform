package com.ecommerce.notification.service;

import com.ecommerce.notification.config.RedisCacheConfig;
import com.ecommerce.notification.dto.NotificationResponse;
import com.ecommerce.notification.entity.NotificationRecord;
import com.ecommerce.notification.entity.ProcessedEvent;
import com.ecommerce.notification.repository.NotificationRepository;
import com.ecommerce.notification.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Dispatches and persists idempotent customer notifications backed by Redis caching for order history queries.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final ProcessedEventRepository processedEventRepository;

    public NotificationService(
            NotificationRepository notificationRepository,
            ProcessedEventRepository processedEventRepository) {
        this.notificationRepository = notificationRepository;
        this.processedEventRepository = processedEventRepository;
    }

    @Transactional
    @CacheEvict(value = RedisCacheConfig.NOTIFICATIONS_BY_ORDER_CACHE, key = "#orderId")
    public void sendEmailNotification(
            UUID eventId,
            UUID orderId,
            String customerId,
            String recipientEmail,
            String notificationType,
            String subject,
            String body) {

        if (processedEventRepository.existsById(eventId)) {
            log.info("Skipping duplicate notification event {}", eventId);
            return;
        }
        processedEventRepository.save(new ProcessedEvent(eventId, notificationType));

        NotificationRecord record = new NotificationRecord(
                UUID.randomUUID(),
                orderId,
                customerId,
                recipientEmail,
                "EMAIL",
                notificationType,
                subject,
                body,
                "SENT"
        );
        notificationRepository.save(record);
        log.info("Dispatched {} notification to {} for order {}: {}",
                notificationType, recipientEmail, orderId, subject);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = RedisCacheConfig.NOTIFICATIONS_BY_ORDER_CACHE, key = "#orderId")
    public List<NotificationResponse> getByOrderId(UUID orderId) {
        return notificationRepository.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(NotificationResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> getByCustomerId(String customerId) {
        return notificationRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(NotificationResponse::from)
                .toList();
    }
}
