package com.ecommerce.inventory.service;

import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.inventory.entity.InventoryItem;
import com.ecommerce.inventory.entity.InventoryReservation;
import com.ecommerce.inventory.entity.ReservationStatus;
import com.ecommerce.inventory.repository.InventoryItemRepository;
import com.ecommerce.inventory.repository.InventoryReservationRepository;
import com.ecommerce.inventory.repository.ProcessedEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryItemRepository itemRepository;
    @Mock
    private InventoryReservationRepository reservationRepository;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;
    @Mock
    private CacheManager cacheManager;
    @Mock
    private Cache cache;

    private InventoryService inventoryService;

    @BeforeEach
    void setUp() {
        inventoryService = new InventoryService(
                itemRepository,
                reservationRepository,
                processedEventRepository,
                kafkaTemplate,
                cacheManager,
                new ObjectMapper()
        );
    }

    @Test
    void reserveForOrder_succeedsAndEvictsCache() {
        UUID orderId = UUID.randomUUID();
        InventoryItem item = new InventoryItem(UUID.randomUUID(), "SKU-1", "Widget", 10, new BigDecimal("25.00"));
        when(processedEventRepository.existsById(any())).thenReturn(false);
        when(itemRepository.findBySkuIn(List.of("SKU-1"))).thenReturn(List.of(item));
        when(cacheManager.getCache(any())).thenReturn(cache);

        OrderCreatedEvent event = new OrderCreatedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                "cust-1",
                "a@example.com",
                List.of(new OrderCreatedEvent.OrderItemPayload("SKU-1", 3, new BigDecimal("25.00"))),
                new BigDecimal("75.00"),
                "USD",
                Instant.now()
        );

        inventoryService.reserveForOrder(event);

        assertThat(item.getAvailableQuantity()).isEqualTo(7);
        assertThat(item.getReservedQuantity()).isEqualTo(3);
        verify(reservationRepository).save(any(InventoryReservation.class));
        verify(cache).evict("SKU-1");
        verify(kafkaTemplate).send(eq(KafkaTopics.INVENTORY_RESERVED), eq(orderId.toString()), any());
    }

    @Test
    void releaseForOrder_restoresReservedStock() {
        UUID orderId = UUID.randomUUID();
        InventoryItem item = new InventoryItem(UUID.randomUUID(), "SKU-1", "Widget", 10, new BigDecimal("25.00"));
        item.reserve(4);
        InventoryReservation reservation = new InventoryReservation(
                UUID.randomUUID(),
                orderId,
                ReservationStatus.RESERVED,
                "[{\"sku\":\"SKU-1\",\"quantity\":4}]"
        );

        when(processedEventRepository.existsById(any())).thenReturn(false);
        when(reservationRepository.findByOrderId(orderId)).thenReturn(Optional.of(reservation));
        when(itemRepository.findBySku("SKU-1")).thenReturn(Optional.of(item));
        when(cacheManager.getCache(any())).thenReturn(cache);

        PaymentFailedEvent failedEvent = new PaymentFailedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                "cust-1",
                "a@example.com",
                new BigDecimal("100.00"),
                "USD",
                "Declined",
                Instant.now()
        );

        inventoryService.releaseForOrder(failedEvent);

        assertThat(item.getAvailableQuantity()).isEqualTo(10);
        assertThat(item.getReservedQuantity()).isZero();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
        verify(kafkaTemplate).send(eq(KafkaTopics.INVENTORY_RELEASED), eq(orderId.toString()), any());
    }
}
