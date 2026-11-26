package com.legacyvault.dto;

import java.util.List;

public record AdminUnmatchedPaymentsResponse(
        List<AdminPaymentTransactionDto> transactions,
        List<PaymentOrderResponse> reviewOrders,
        int page,
        int size,
        long totalTransactions,
        long totalReviewOrders
) { }
