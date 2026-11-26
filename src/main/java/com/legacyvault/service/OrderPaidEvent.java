package com.legacyvault.service;

import com.legacyvault.entity.BillingCycle;

import java.math.BigDecimal;

public record OrderPaidEvent(
        String orderId,
        String userId,
        String planId,
        BillingCycle billingCycle,
        BigDecimal amount,
        String currency,
        String paymentCode,
        String transactionId
) { }
