package com.ecommerce.inventory.service;

import com.ecommerce.events.InventoryReleasedEvent;
import com.ecommerce.events.InventoryReservationFailedEvent;
import com.ecommerce.events.InventoryReservedEvent;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.inventory.config.RedisCacheConfig;
import com.ecommerce.inventory.dto.InventoryRequest;
import com.ecommerce.inventory.dto.InventoryResponse;
import com.ecommerce.inventory.entity.InventoryItem;
import com.ecommerce.inventory.entity.InventoryReservation;
import com.ecommerce.inventory.entity.ProcessedEvent;
import com.ecommerce.inventory.entity.ReservationStatus;
import com.ecommerce.inventory.repository.InventoryItemRepository;
import com.ecommerce.inventory.repository.InventoryReservationRepository;
import com.ecommerce.inventory.repository.ProcessedEventRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Core inventory domain service backed by PostgreSQL (optimistic locking), Redis cache, and Kafka events.
 */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    private final InventoryItemRepository itemRepository;
    private final InventoryReservationRepository reservationRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final CacheManager cacheManager;
    private final ObjectMapper objectMapper;

    public InventoryService(
            InventoryItemRepository itemRepository,
            InventoryReservationRepository reservationRepository,
            ProcessedEventRepository processedEventRepository,
            KafkaTemplate<String, Object> kafkaTemplate,
            CacheManager cacheManager,
            ObjectMapper objectMapper) {
        this.itemRepository = itemRepository;
        this.reservationRepository = reservationRepository;
        this.processedEventRepository = processedEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.cacheManager = cacheManager;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    @Cacheable(value = RedisCacheConfig.INVENTORY_SKU_CACHE, key = "#sku")
    public InventoryResponse getBySku(String sku) {
        InventoryItem item = itemRepository.findBySku(sku)
                .orElseThrow(() -> new NoSuchElementException("SKU not found: " + sku));
        return InventoryResponse.from(item);
    }

    @Transactional(readOnly = true)
    public List<InventoryResponse> listAll() {
        return itemRepository.findAll().stream()
                .map(InventoryResponse::from)
                .toList();
    }

    @Transactional
    @CachePut(value = RedisCacheConfig.INVENTORY_SKU_CACHE, key = "#request.sku()")
    public InventoryResponse upsertItem(InventoryRequest request) {
        InventoryItem item = itemRepository.findBySku(request.sku())
                .map(existing -> {
                    existing.setProductName(request.productName());
                    existing.setUnitPrice(request.unitPrice());
                    int delta = request.availableQuantity() - existing.getAvailableQuantity();
                    if (delta > 0) {
                        existing.restock(delta);
                    }
                    return existing;
                })
                .orElseGet(() -> new InventoryItem(
                        UUID.randomUUID(),
                        request.sku(),
                        request.productName(),
                        request.availableQuantity(),
                        request.unitPrice()
                ));

        return InventoryResponse.from(itemRepository.save(item));
    }

    @Transactional
    @CachePut(value = RedisCacheConfig.INVENTORY_SKU_CACHE, key = "#sku")
    public InventoryResponse restock(String sku, int quantity) {
        InventoryItem item = itemRepository.findBySku(sku)
                .orElseThrow(() -> new NoSuchElementException("SKU not found: " + sku));
        item.restock(quantity);
        return InventoryResponse.from(itemRepository.save(item));
    }

    @Transactional
    public void reserveForOrder(OrderCreatedEvent event) {
        if (processedEventRepository.existsById(event.eventId())) {
            log.info("Skipping duplicate OrderCreatedEvent {}", event.eventId());
            return;
        }
        processedEventRepository.save(new ProcessedEvent(event.eventId(), "OrderCreatedEvent"));

        List<String> requestedSkus = event.items().stream()
                .map(OrderCreatedEvent.OrderItemPayload::sku)
                .toList();
        Map<String, InventoryItem> itemsBySku = itemRepository.findBySkuIn(requestedSkus).stream()
                .collect(Collectors.toMap(InventoryItem::getSku, Function.identity()));

        List<String> unavailableSkus = new ArrayList<>();
        for (OrderCreatedEvent.OrderItemPayload line : event.items()) {
            InventoryItem item = itemsBySku.get(line.sku());
            if (item == null || item.getAvailableQuantity() < line.quantity()) {
                unavailableSkus.add(line.sku());
            }
        }

        if (!unavailableSkus.isEmpty()) {
            InventoryReservationFailedEvent failedEvent = new InventoryReservationFailedEvent(
                    UUID.randomUUID(),
                    event.correlationId(),
                    event.orderId(),
                    event.customerId(),
                    event.customerEmail(),
                    "Insufficient inventory for SKUs: " + String.join(", ", unavailableSkus),
                    unavailableSkus,
                    Instant.now()
            );
            kafkaTemplate.send(KafkaTopics.INVENTORY_FAILED, event.orderId().toString(), failedEvent);
            log.warn("Inventory reservation failed for order {}: {}", event.orderId(), unavailableSkus);
            return;
        }

        List<InventoryReservedEvent.ReservedItem> reservedItems = new ArrayList<>();
        for (OrderCreatedEvent.OrderItemPayload line : event.items()) {
            InventoryItem item = itemsBySku.get(line.sku());
            item.reserve(line.quantity());
            itemRepository.save(item);
            evictSkuCache(item.getSku());
            reservedItems.add(new InventoryReservedEvent.ReservedItem(line.sku(), line.quantity()));
        }

        UUID reservationId = UUID.randomUUID();
        InventoryReservation reservation = new InventoryReservation(
                reservationId,
                event.orderId(),
                ReservationStatus.RESERVED,
                serializeReservedItems(reservedItems)
        );
        reservationRepository.save(reservation);

        InventoryReservedEvent reservedEvent = new InventoryReservedEvent(
                UUID.randomUUID(),
                event.correlationId(),
                event.orderId(),
                reservationId,
                event.customerId(),
                event.customerEmail(),
                reservedItems,
                event.totalAmount(),
                event.currency(),
                Instant.now()
        );
        kafkaTemplate.send(KafkaTopics.INVENTORY_RESERVED, event.orderId().toString(), reservedEvent);
        log.info("Reserved inventory {} for order {}", reservationId, event.orderId());
    }

    @Transactional
    public void releaseForOrder(PaymentFailedEvent event) {
        if (processedEventRepository.existsById(event.eventId())) {
            log.info("Skipping duplicate PaymentFailedEvent {}", event.eventId());
            return;
        }
        processedEventRepository.save(new ProcessedEvent(event.eventId(), "PaymentFailedEvent"));

        InventoryReservation reservation = reservationRepository.findByOrderId(event.orderId()).orElse(null);
        if (reservation == null || reservation.getStatus() == ReservationStatus.RELEASED) {
            log.info("No active reservation to release for order {}", event.orderId());
            return;
        }

        List<InventoryReservedEvent.ReservedItem> reservedItems = deserializeReservedItems(reservation.getItemsJson());
        for (InventoryReservedEvent.ReservedItem line : reservedItems) {
            itemRepository.findBySku(line.sku()).ifPresent(item -> {
                item.release(line.quantity());
                itemRepository.save(item);
                evictSkuCache(item.getSku());
            });
        }

        reservation.markReleased();
        reservationRepository.save(reservation);

        InventoryReleasedEvent releasedEvent = new InventoryReleasedEvent(
                UUID.randomUUID(),
                event.correlationId(),
                event.orderId(),
                reservation.getId(),
                "Compensating release after payment failure: " + event.reason(),
                Instant.now()
        );
        kafkaTemplate.send(KafkaTopics.INVENTORY_RELEASED, event.orderId().toString(), releasedEvent);
        log.info("Released inventory reservation {} for order {}", reservation.getId(), event.orderId());
    }

    private void evictSkuCache(String sku) {
        Cache cache = cacheManager.getCache(RedisCacheConfig.INVENTORY_SKU_CACHE);
        if (cache != null) {
            cache.evict(sku);
        }
    }

    private String serializeReservedItems(List<InventoryReservedEvent.ReservedItem> items) {
        try {
            return objectMapper.writeValueAsString(items);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize reserved items", ex);
        }
    }

    private List<InventoryReservedEvent.ReservedItem> deserializeReservedItems(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize reserved items", ex);
        }
    }
}
