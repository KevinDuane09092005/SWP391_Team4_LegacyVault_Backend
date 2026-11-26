package com.legacyvault.controller;

import com.legacyvault.dto.AdminAssignPaymentRequest;
import com.legacyvault.dto.AdminPaymentOverviewResponse;
import com.legacyvault.dto.AdminUnmatchedPaymentsResponse;
import com.legacyvault.dto.PaymentOrderResponse;
import com.legacyvault.service.SepayPaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/v1/admin/payments", "/api/admin/payments"})
public class AdminPaymentController {

    private final SepayPaymentService sepayPaymentService;

    public AdminPaymentController(SepayPaymentService sepayPaymentService) {
        this.sepayPaymentService = sepayPaymentService;
    }

    @GetMapping("/overview")
    public AdminPaymentOverviewResponse getPaymentOverview() {
        return sepayPaymentService.getPaymentOverview();
    }

    @GetMapping("/unmatched")
    public AdminUnmatchedPaymentsResponse listUnmatchedPayments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return sepayPaymentService.listUnmatchedAndReview(page, size);
    }

    @PostMapping("/{transactionId}/assign")
    public PaymentOrderResponse assignTransactionToOrder(
            @PathVariable String transactionId,
            @Valid @RequestBody AdminAssignPaymentRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        String adminId = authentication != null ? authentication.getName() : "admin";
        String ipAddress = httpRequest != null ? httpRequest.getRemoteAddr() : "127.0.0.1";
        return sepayPaymentService.assignTransactionToOrder(adminId, ipAddress, transactionId, request);
    }
}
