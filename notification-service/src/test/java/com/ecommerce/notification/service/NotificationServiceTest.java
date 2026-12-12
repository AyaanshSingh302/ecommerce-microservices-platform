package com.ecommerce.notification.service;

import com.ecommerce.notification.entity.NotificationRecord;
import com.ecommerce.notification.repository.NotificationRepository;
import com.ecommerce.notification.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private ProcessedEventRepository processedEventRepository;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(notificationRepository, processedEventRepository);
    }

    @Test
    void sendEmailNotification_skipsDuplicateEvents() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        notificationService.sendEmailNotification(
                eventId,
                orderId,
                "cust-1",
                "cust@example.com",
                "ORDER_CONFIRMED",
                "Confirmed",
                "Body"
        );

        verify(notificationRepository, never()).save(any(NotificationRecord.class));
    }

    @Test
    void sendEmailNotification_persistsNewNotification() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        notificationService.sendEmailNotification(
                eventId,
                orderId,
                "cust-1",
                "cust@example.com",
                "ORDER_CONFIRMED",
                "Confirmed",
                "Body"
        );

        verify(processedEventRepository).save(any());
        verify(notificationRepository).save(any(NotificationRecord.class));
    }
}
