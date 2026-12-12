package com.ecommerce.inventory.dto;

import com.ecommerce.inventory.entity.InventoryItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InventoryResponse(
        UUID id,
        String sku,
        String productName,
        int availableQuantity,
        int reservedQuantity,
        BigDecimal unitPrice,
        Instant updatedAt
) {
    public static InventoryResponse from(InventoryItem item) {
        return new InventoryResponse(
                item.getId(),
                item.getSku(),
                item.getProductName(),
                item.getAvailableQuantity(),
                item.getReservedQuantity(),
                item.getUnitPrice(),
                item.getUpdatedAt()
        );
    }
}
