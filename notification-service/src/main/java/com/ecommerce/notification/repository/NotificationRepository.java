package com.ecommerce.notification.repository;

import com.ecommerce.notification.entity.NotificationRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<NotificationRecord, UUID> {
    List<NotificationRecord> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    List<NotificationRecord> findByCustomerIdOrderByCreatedAtDesc(String customerId);
}
