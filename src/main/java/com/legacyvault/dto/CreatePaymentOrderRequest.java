package com.legacyvault.dto;

import com.legacyvault.entity.BillingCycle;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CreatePaymentOrderRequest(
        @NotBlank @Pattern(regexp = "^(essentials|plus)$", message = "Only paid plans require a SePay order.") String planId,
        @NotNull BillingCycle billingCycle
) { }
