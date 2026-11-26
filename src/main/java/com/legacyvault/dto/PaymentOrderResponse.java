package com.legacyvault.dto;

import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.PaymentOrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PaymentOrderResponse(
        String orderId,
        String userId,
        String userFullName,
        String userEmail,
        String planId,
        BillingCycle billingCycle,
        BigDecimal amount,
        String currency,
        String paymentCode,
        String transferContent,
        PaymentOrderStatus status,
        String reviewReason,
        String bankName,
        String accountNumber,
        String accountName,
        String qrCodeUrl,
        LocalDateTime expiresAt,
        LocalDateTime paidAt,
        LocalDateTime createdAt,
        LocalDateTime serverTime,
        SubscriptionResponse subscription
) { }
