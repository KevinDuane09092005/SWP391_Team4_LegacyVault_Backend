package com.legacyvault.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "payment_transactions",
        indexes = {
                @Index(name = "idx_payment_tx_sepay_id", columnList = "sepay_id", unique = true),
                @Index(name = "idx_payment_tx_order_id", columnList = "order_id"),
                @Index(name = "idx_payment_tx_match_status", columnList = "match_status")
        }
)
public class PaymentTransaction {

    @Id
    @Column(name = "transaction_id", nullable = false, updatable = false, length = 36,
            columnDefinition = "CHAR(36)")
    private String transactionId;

    @Column(name = "user_id", length = 36, columnDefinition = "CHAR(36)")
    private String userId;

    @Column(name = "plan_id", length = 24)
    private String planId;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_cycle", length = 12)
    private BillingCycle billingCycle;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private PaymentStatus status;

    @Column(name = "provider_transaction_reference", length = 128)
    private String providerTransactionReference;

    @Column(name = "failure_code", length = 48)
    private String failureCode;

    @Column(name = "failure_message", length = 255)
    private String failureMessage;

    @Column(name = "payment_method_brand", length = 24)
    private String paymentMethodBrand;

    @Column(name = "payment_method_last_four", length = 4)
    private String paymentMethodLastFour;

    @Column(name = "sepay_id", unique = true)
    private Long sepayId;

    @Column(name = "order_id", length = 36, columnDefinition = "CHAR(36)")
    private String orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_status", length = 24)
    private TransactionMatchStatus matchStatus;

    @Column(name = "extracted_payment_code", length = 32)
    private String extractedPaymentCode;

    @Column(name = "bank_gateway", length = 64)
    private String bankGateway;

    @Column(name = "account_number", length = 64)
    private String accountNumber;

    @Column(name = "transfer_content", length = 500)
    private String transferContent;

    @Column(name = "transaction_date")
    private LocalDateTime transactionDate;

    @Column(name = "raw_payload", columnDefinition = "TEXT")
    private String rawPayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected PaymentTransaction() {
    }

    public PaymentTransaction(String transactionId, String userId, String planId, BillingCycle billingCycle,
                              BigDecimal amount, String currency, PaymentStatus status,
                              String providerTransactionReference, String failureCode,
                              String failureMessage, String paymentMethodBrand, String paymentMethodLastFour) {
        this.transactionId = transactionId;
        this.userId = userId;
        this.planId = planId;
        this.billingCycle = billingCycle;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.providerTransactionReference = providerTransactionReference;
        this.failureCode = failureCode;
        this.failureMessage = failureMessage;
        this.paymentMethodBrand = paymentMethodBrand;
        this.paymentMethodLastFour = paymentMethodLastFour;
    }

    public static PaymentTransaction fromSepayWebhook(
            String transactionId,
            Long sepayId,
            String orderId,
            String userId,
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
            String failureMessage
    ) {
        PaymentTransaction tx = new PaymentTransaction(
                transactionId,
                userId,
                planId,
                billingCycle,
                amount,
                currency,
                status,
                referenceCode,
                failureCode,
                failureMessage,
                bankGateway != null ? bankGateway : "SEPAY",
                accountNumber != null && accountNumber.length() >= 4
                        ? accountNumber.substring(accountNumber.length() - 4)
                        : null
        );
        tx.sepayId = sepayId;
        tx.orderId = orderId;
        tx.matchStatus = matchStatus;
        tx.extractedPaymentCode = extractedPaymentCode;
        tx.bankGateway = bankGateway;
        tx.accountNumber = accountNumber;
        tx.transferContent = transferContent;
        tx.transactionDate = transactionDate;
        tx.rawPayload = rawPayload;
        return tx;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public void assignToOrder(PaymentOrder order, String note) {
        this.orderId = order.getOrderId();
        this.userId = order.getUserId();
        this.planId = order.getPlanId();
        this.billingCycle = order.getBillingCycle();
        this.status = PaymentStatus.SUCCEEDED;
        this.matchStatus = TransactionMatchStatus.MANUAL_ASSIGNED;
        this.failureCode = null;
        this.failureMessage = note;
    }

    public String getTransactionId() { return transactionId; }
    public String getUserId() { return userId; }
    public String getPlanId() { return planId; }
    public BillingCycle getBillingCycle() { return billingCycle; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public String getProviderTransactionReference() { return providerTransactionReference; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public String getPaymentMethodBrand() { return paymentMethodBrand; }
    public String getPaymentMethodLastFour() { return paymentMethodLastFour; }
    public Long getSepayId() { return sepayId; }
    public String getOrderId() { return orderId; }
    public TransactionMatchStatus getMatchStatus() { return matchStatus; }
    public String getExtractedPaymentCode() { return extractedPaymentCode; }
    public String getBankGateway() { return bankGateway; }
    public String getAccountNumber() { return accountNumber; }
    public String getTransferContent() { return transferContent; }
    public LocalDateTime getTransactionDate() { return transactionDate; }
    public String getRawPayload() { return rawPayload; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
