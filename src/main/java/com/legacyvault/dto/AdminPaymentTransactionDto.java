package com.legacyvault.dto;

import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.PaymentStatus;
import com.legacyvault.entity.TransactionMatchStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminPaymentTransactionDto(
        String transactionId,
        Long sepayId,
        String orderId,
        String userId,
        String userFullName,
        String userEmail,
        String planId,
        BillingCycle billingCycle,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        TransactionMatchStatus matchStatus,
        String extractedPaymentCode,
        String bankGateway,
        String accountNumber,
        String transferContent,
        String referenceCode,
        LocalDateTime transactionDate,
        String rawPayload,
        String failureCode,
        String failureMessage,
        LocalDateTime createdAt
) { }
