package com.legacyvault.dto;

import java.math.BigDecimal;
import java.util.List;

public record AdminPaymentOverviewResponse(
        BigDecimal totalRevenueVnd,
        BigDecimal essentialsRevenueVnd,
        BigDecimal yearlyPlanRevenueVnd,
        long totalSucceededCount,
        long unmatchedReviewCount,
        List<AdminPaymentTransactionDto> succeededTransactions
) { }
