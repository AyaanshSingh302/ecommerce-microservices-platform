package com.ecommerce.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

public record CreateOrderRequest(
        @NotBlank String customerId,
        @NotBlank @Email String customerEmail,
        @NotBlank String currency,
        @NotEmpty @Valid List<OrderLineRequest> items
) {
    public record OrderLineRequest(
            @NotBlank String sku,
            @Min(1) int quantity,
            @NotNull @DecimalMin("0.00") BigDecimal unitPrice
    ) {
    }
}
