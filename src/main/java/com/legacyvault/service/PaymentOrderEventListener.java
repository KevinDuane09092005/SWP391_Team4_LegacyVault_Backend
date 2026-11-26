package com.legacyvault.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class PaymentOrderEventListener {

    private static final Logger logger = LoggerFactory.getLogger(PaymentOrderEventListener.class);

    private final NotificationService notificationService;

    public PaymentOrderEventListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderPaid(OrderPaidEvent event) {
        try {
            String displayName = "plus".equalsIgnoreCase(event.planId()) ? "Yearly Plan" : "Essentials";
            notificationService.createNotification(
                    event.userId(),
                    "Subscription activated via SePay",
                    "Your " + displayName + " subscription is active. Payment code: " + event.paymentCode() + ".",
                    "PAYMENT_SUCCEEDED",
                    "Success",
                    "/dashboard/owner/billing"
            );
        } catch (Exception ex) {
            logger.error("Failed to create post-commit notification for paid order {}", event.orderId(), ex);
        }
    }
}
