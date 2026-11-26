package com.legacyvault.dto;

public record SepayWebhookResponse(
        boolean success,
        String status,
        String message,
        String orderId,
        String paymentCode
) { }
