package com.legacyvault.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BillingRenewalScheduler {

    private static final Logger logger = LoggerFactory.getLogger(BillingRenewalScheduler.class);
    private final BillingService billingService;
    private final SepayPaymentService sepayPaymentService;
    private final SubscriptionLifecycleService subscriptionLifecycleService;

    public BillingRenewalScheduler(BillingService billingService) {
        this(billingService, null, null);
    }

    public BillingRenewalScheduler(BillingService billingService, SepayPaymentService sepayPaymentService) {
        this(billingService, sepayPaymentService, null);
    }

    @Autowired
    public BillingRenewalScheduler(
            BillingService billingService,
            SepayPaymentService sepayPaymentService,
            SubscriptionLifecycleService subscriptionLifecycleService) {
        this.billingService = billingService;
        this.sepayPaymentService = sepayPaymentService;
        this.subscriptionLifecycleService = subscriptionLifecycleService;
    }

    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void processDueRenewals() {
        if (subscriptionLifecycleService != null) {
            try {
                subscriptionLifecycleService.scanAndProcessSubscriptions();
            } catch (RuntimeException exception) {
                logger.error("Subscription lifecycle scan failed; it will retry on the next scheduled run.", exception);
            }
        }

        try {
            billingService.processDueRenewals();
        } catch (RuntimeException exception) {
            logger.error("Billing renewal scan failed; it will retry on the next scheduled run.", exception);
        }

        if (sepayPaymentService != null) {
            try {
                sepayPaymentService.expireOverdueOrders();
            } catch (RuntimeException exception) {
                logger.error("SePay order expiry scan failed; it will retry on the next scheduled run.", exception);
            }
        }
    }
}
