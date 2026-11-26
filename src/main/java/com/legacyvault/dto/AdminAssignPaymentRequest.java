package com.legacyvault.dto;

import jakarta.validation.constraints.NotBlank;

public record AdminAssignPaymentRequest(
        @NotBlank String orderId,
        String note
) { }
