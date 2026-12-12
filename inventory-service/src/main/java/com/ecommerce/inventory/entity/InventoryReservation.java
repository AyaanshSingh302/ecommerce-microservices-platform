package com.ecommerce.inventory.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Tracks per-order inventory reservations so compensation on payment failure can restore exact quantities.
 */
@Entity
@Table(name = "inventory_reservations")
public class InventoryReservation {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ReservationStatus status;

    @Column(name = "items_json", nullable = false, columnDefinition = "TEXT")
    private String itemsJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected InventoryReservation() {
    }

    public InventoryReservation(UUID id, UUID orderId, ReservationStatus status, String itemsJson) {
        this.id = id;
        this.orderId = orderId;
        this.status = status;
        this.itemsJson = itemsJson;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void markReleased() {
        this.status = ReservationStatus.RELEASED;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public String getItemsJson() {
        return itemsJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
