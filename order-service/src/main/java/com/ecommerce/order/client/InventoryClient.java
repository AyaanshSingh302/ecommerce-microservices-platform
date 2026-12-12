package com.ecommerce.order.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Synchronous Eureka-discovered Feign client for optional stock pre-check, guarded by Resilience4j.
 */
@FeignClient(name = "inventory-service")
public interface InventoryClient {

    @GetMapping("/api/v1/inventory/{sku}")
    @CircuitBreaker(name = "inventoryClient", fallbackMethod = "fallbackStock")
    @Retry(name = "inventoryClient")
    Optional<InventoryLookup> getSkuStock(@PathVariable("sku") String sku);

    default Optional<InventoryLookup> fallbackStock(String sku, Throwable ex) {
        // Degrade gracefully when inventory-service is unreachable; async Kafka Saga handles authoritative check.
        return Optional.empty();
    }

    record InventoryLookup(
            String sku,
            String productName,
            int availableQuantity,
            BigDecimal unitPrice
    ) {
    }
}
