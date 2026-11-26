package com.legacyvault.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class SepayProperties {

    @Value("${sepay.webhook-api-key:dev-sepay-secret-key-change-me}")
    private String webhookApiKey;

    @Value("${sepay.bank-name:VietinBank}")
    private String bankName;

    @Value("${sepay.account-number:101234567890}")
    private String accountNumber;

    @Value("${sepay.account-name:LEGACY VAULT}")
    private String accountName;

    @Value("${sepay.payment-code-prefix:LV}")
    private String paymentCodePrefix;

    @Value("${sepay.order-expiry-minutes:15}")
    private int orderExpiryMinutes;

    @Value("${sepay.qr-base-url:https://qr.sepay.vn/img}")
    private String qrBaseUrl;

    @Value("${sepay.prices.essentials-monthly-vnd:99000}")
    private BigDecimal essentialsMonthlyVnd;

    @Value("${sepay.prices.plus-yearly-vnd:1990000}")
    private BigDecimal plusYearlyVnd;

    @Value("${sepay.subscription.essentials-duration-seconds:180}")
    private long essentialsDurationSeconds = 180;

    @Value("${sepay.subscription.plus-duration-seconds:300}")
    private long plusDurationSeconds = 300;

    @Value("${sepay.subscription.renewal-warning-seconds:90}")
    private long renewalWarningSeconds = 90;

    public String getWebhookApiKey() { return webhookApiKey; }
    public void setWebhookApiKey(String webhookApiKey) { this.webhookApiKey = webhookApiKey; }

    public String getBankName() { return bankName; }
    public void setBankName(String bankName) { this.bankName = bankName; }

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }

    public String getAccountName() { return accountName; }
    public void setAccountName(String accountName) { this.accountName = accountName; }

    public String getPaymentCodePrefix() { return paymentCodePrefix; }
    public void setPaymentCodePrefix(String paymentCodePrefix) { this.paymentCodePrefix = paymentCodePrefix; }

    public int getOrderExpiryMinutes() { return orderExpiryMinutes; }
    public void setOrderExpiryMinutes(int orderExpiryMinutes) { this.orderExpiryMinutes = orderExpiryMinutes; }

    public String getQrBaseUrl() { return qrBaseUrl; }
    public void setQrBaseUrl(String qrBaseUrl) { this.qrBaseUrl = qrBaseUrl; }

    public BigDecimal getEssentialsMonthlyVnd() { return essentialsMonthlyVnd; }
    public void setEssentialsMonthlyVnd(BigDecimal essentialsMonthlyVnd) { this.essentialsMonthlyVnd = essentialsMonthlyVnd; }

    public BigDecimal getPlusYearlyVnd() { return plusYearlyVnd; }
    public void setPlusYearlyVnd(BigDecimal plusYearlyVnd) { this.plusYearlyVnd = plusYearlyVnd; }

    public long getEssentialsDurationSeconds() { return essentialsDurationSeconds; }
    public void setEssentialsDurationSeconds(long essentialsDurationSeconds) { this.essentialsDurationSeconds = essentialsDurationSeconds; }

    public long getPlusDurationSeconds() { return plusDurationSeconds; }
    public void setPlusDurationSeconds(long plusDurationSeconds) { this.plusDurationSeconds = plusDurationSeconds; }

    public long getRenewalWarningSeconds() { return renewalWarningSeconds; }
    public void setRenewalWarningSeconds(long renewalWarningSeconds) { this.renewalWarningSeconds = renewalWarningSeconds; }
}
