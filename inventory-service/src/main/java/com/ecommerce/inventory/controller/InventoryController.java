package com.ecommerce.inventory.controller;

import com.ecommerce.inventory.dto.InventoryRequest;
import com.ecommerce.inventory.dto.InventoryResponse;
import com.ecommerce.inventory.dto.RestockRequest;
import com.ecommerce.inventory.service.InventoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for querying and managing SKU inventory with Redis caching.
 */
@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public List<InventoryResponse> listAll() {
        return inventoryService.listAll();
    }

    @GetMapping("/{sku}")
    public InventoryResponse getBySku(@PathVariable String sku) {
        return inventoryService.getBySku(sku);
    }

    @PostMapping
    public ResponseEntity<InventoryResponse> upsertItem(@Valid @RequestBody InventoryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(inventoryService.upsertItem(request));
    }

    @PutMapping("/{sku}/restock")
    public InventoryResponse restock(@PathVariable String sku, @Valid @RequestBody RestockRequest request) {
        return inventoryService.restock(sku, request.quantity());
    }
}
