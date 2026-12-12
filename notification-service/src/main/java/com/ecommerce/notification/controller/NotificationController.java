package com.ecommerce.notification.controller;

import com.ecommerce.notification.dto.NotificationResponse;
import com.ecommerce.notification.service.NotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/order/{orderId}")
    public List<NotificationResponse> getByOrder(@PathVariable UUID orderId) {
        return notificationService.getByOrderId(orderId);
    }

    @GetMapping("/customer/{customerId}")
    public List<NotificationResponse> getByCustomer(@PathVariable String customerId) {
        return notificationService.getByCustomerId(customerId);
    }
}
