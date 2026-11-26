package com.legacyvault.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "payment_orders",
        indexes = {
                @Index(name = "idx_payment_orders_code", columnList = "payment_code", unique = true),
                @Index(name = "idx_payment_orders_status_expires", columnList = "status, expires_at"),
                @Index(name = "idx_payment_orders_user", columnList = "user_id")
        }
)
public class PaymentOrder {

    @Id
    @Column(name = "order_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String orderId;

    @Column(name = "user_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String userId;

    @Column(name = "plan_id", nullable = false, length = 24)
    private String planId;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_cycle", nullable = false, length = 12)
    private BillingCycle billingCycle;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "payment_code", nullable = false, unique = true, length = 20)
    private String paymentCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentOrderStatus status;

    @Column(name = "review_reason", length = 64)
    private String reviewReason;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Version
    @Column(nullable = false)
    private int version;

    protected PaymentOrder() {
    }

    public PaymentOrder(String orderId, String userId, String planId, BillingCycle billingCycle,
                        BigDecimal amount, String currency, String paymentCode,
                        PaymentOrderStatus status, LocalDateTime expiresAt) {
        this.orderId = orderId;
        this.userId = userId;
        this.planId = planId;
        this.billingCycle = billingCycle;
        this.amount = amount;
        this.currency = currency;
        this.paymentCode = paymentCode;
        this.status = status;
        this.expiresAt = expiresAt;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public String getOrderId() { return orderId; }
    public String getUserId() { return userId; }
    public String getPlanId() { return planId; }
    public BillingCycle getBillingCycle() { return billingCycle; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getPaymentCode() { return paymentCode; }
    public PaymentOrderStatus getStatus() { return status; }
    public String getReviewReason() { return reviewReason; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getPaidAt() { return paidAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public int getVersion() { return version; }

    public void markPaid(LocalDateTime paidAt) {
        this.status = PaymentOrderStatus.PAID;
        this.paidAt = paidAt;
        this.reviewReason = null;
    }

    public void markExpired() {
        if (this.status == PaymentOrderStatus.PENDING) {
            this.status = PaymentOrderStatus.EXPIRED;
        }
    }

    public void markCancelled() {
        if (this.status == PaymentOrderStatus.PENDING) {
            this.status = PaymentOrderStatus.CANCELLED;
        }
    }

    public void markNeedsReview(String reason) {
        this.status = PaymentOrderStatus.NEEDS_REVIEW;
        this.reviewReason = reason;
    }
}
