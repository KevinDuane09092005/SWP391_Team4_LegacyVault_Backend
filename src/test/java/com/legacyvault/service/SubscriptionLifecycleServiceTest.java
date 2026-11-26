package com.legacyvault.service;

import com.legacyvault.config.SepayProperties;
import com.legacyvault.dto.CheckoutRequest;
import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.DeadMansSwitch;
import com.legacyvault.entity.SubscriptionStatus;
import com.legacyvault.entity.User;
import com.legacyvault.entity.UserSubscription;
import com.legacyvault.repository.DeadMansSwitchRepository;
import com.legacyvault.repository.PaymentMethodRepository;
import com.legacyvault.repository.PaymentTransactionRepository;
import com.legacyvault.repository.UserRepository;
import com.legacyvault.repository.UserSubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionLifecycleServiceTest {

    @Mock private UserSubscriptionRepository subscriptionRepository;
    @Mock private UserRepository userRepository;
    @Mock private DeadMansSwitchRepository dmsRepository;
    @Mock private EmailService emailService;
    @Mock private NotificationService notificationService;
    @Mock private PaymentMethodRepository paymentMethodRepository;
    @Mock private PaymentTransactionRepository transactionRepository;
    @Mock private PaymentGateway paymentGateway;

    private SepayProperties sepayProperties;
    private SubscriptionLifecycleService lifecycleService;
    private BillingService billingService;

    @BeforeEach
    void setUp() {
        sepayProperties = new SepayProperties();
        sepayProperties.setEssentialsDurationSeconds(180L); // 3 minutes
        sepayProperties.setPlusDurationSeconds(300L);       // 5 minutes
        sepayProperties.setRenewalWarningSeconds(90L);      // 90 seconds

        lifecycleService = new SubscriptionLifecycleService(
                subscriptionRepository,
                userRepository,
                dmsRepository,
                sepayProperties,
                emailService,
                notificationService
        );

        billingService = new BillingService(
                paymentMethodRepository,
                transactionRepository,
                subscriptionRepository,
                new PlanCatalogService(),
                paymentGateway,
                notificationService,
                lifecycleService
        );
    }

    @Test
    void freshEssentialsActivation_setsThreeMinutePeriod_andDisablesAutoRenew() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 9, 0, 0);
        when(subscriptionRepository.findByUserId("user-1")).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        UserSubscription sub = lifecycleService.activateOrStackPaidSubscription("user-1", "essentials", now);

        assertEquals("essentials", sub.getPlanId());
        assertEquals(BillingCycle.MONTHLY, sub.getBillingCycle());
        assertEquals(SubscriptionStatus.ACTIVE, sub.getStatus());
        assertFalse(sub.isAutoRenew());
        assertEquals(now, sub.getStartedAt());
        assertEquals(now.plusSeconds(180), sub.getCurrentPeriodEndsAt());
    }

    @Test
    void stackingYearlyPlanOntoActiveEssentials_preservesRemainingSecondsAndUpgradesToPlus() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 9, 2, 0);
        // User has 60 seconds left on Essentials
        UserSubscription existing = new UserSubscription(
                "sub-1", "user-1", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(120), now.plusSeconds(60), false
        );
        when(subscriptionRepository.findByUserId("user-1")).thenReturn(Optional.of(existing));
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        // Buys Yearly Plan (+300s) -> total remaining should be 60s + 300s = 360s
        UserSubscription stacked = lifecycleService.activateOrStackPaidSubscription("user-1", "plus", now);

        assertEquals("plus", stacked.getPlanId());
        assertEquals(BillingCycle.YEARLY, stacked.getBillingCycle());
        assertEquals(SubscriptionStatus.ACTIVE, stacked.getStatus());
        assertEquals(now.plusSeconds(360), stacked.getCurrentPeriodEndsAt());
    }

    @Test
    void stackingEssentialsOntoActiveYearlyPlan_addsThreeMinutesAndKeepsPlusTier() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 9, 3, 0);
        // User has 120 seconds left on Yearly Plan (plus)
        UserSubscription existing = new UserSubscription(
                "sub-1", "user-1", "plus", BillingCycle.YEARLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(180), now.plusSeconds(120), false
        );
        when(subscriptionRepository.findByUserId("user-1")).thenReturn(Optional.of(existing));
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        // Buys Essentials (+180s) -> total remaining = 120s + 180s = 300s, keeps "plus"
        UserSubscription stacked = lifecycleService.activateOrStackPaidSubscription("user-1", "essentials", now);

        assertEquals("plus", stacked.getPlanId());
        assertEquals(BillingCycle.YEARLY, stacked.getBillingCycle());
        assertEquals(now.plusSeconds(300), stacked.getCurrentPeriodEndsAt());
    }

    @Test
    void samePlanRenewalStacksOntoRemainingTime() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 9, 2, 15);
        UserSubscription existing = new UserSubscription(
                "sub-1", "user-1", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(135), now.plusSeconds(45), false
        );
        when(subscriptionRepository.findByUserId("user-1")).thenReturn(Optional.of(existing));
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        UserSubscription renewed = lifecycleService.activateOrStackPaidSubscription("user-1", "essentials", now);

        assertEquals("essentials", renewed.getPlanId());
        assertEquals(now.plusSeconds(225), renewed.getCurrentPeriodEndsAt());
    }

    @Test
    void renewalReminderEmail_isSentExactlyOnceWithinWarningThreshold_andResetsWhenStacked() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 9, 1, 35);
        LocalDateTime periodEnd = now.plusSeconds(85); // <= 90s threshold
        UserSubscription sub = new UserSubscription(
                "sub-warn-1", "user-warn", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(95), periodEnd, false
        );

        User owner = new User();
        owner.setId("user-warn");
        owner.setEmail("owner@example.com");
        owner.setFullName("Sinh Le");
        when(userRepository.findById("user-warn")).thenReturn(Optional.of(owner));

        // First scan at 85s remaining -> sends reminder email & notification
        lifecycleService.evaluateSubscription(sub, now);
        verify(emailService, times(1)).sendSubscriptionRenewalReminderEmail(
                eq("owner@example.com"), eq("Sinh Le"), eq("Essentials"), eq(85L), eq(periodEnd));
        verify(notificationService, times(1)).createNotification(
                eq("user-warn"), anyString(), anyString(), eq("SUBSCRIPTION_EXPIRING_SOON"), anyString(), anyString());

        // Second scan 5s later (80s remaining, same periodEnd) -> NO duplicate email
        lifecycleService.evaluateSubscription(sub, now.plusSeconds(5));
        verify(emailService, times(1)).sendSubscriptionRenewalReminderEmail(
                anyString(), anyString(), anyString(), anyLong(), any());

        // User stacks another +180s -> new periodEnd gets its own reminder when reaching <= 90s later
        LocalDateTime newEnd = periodEnd.plusSeconds(180);
        sub.activate("essentials", BillingCycle.MONTHLY, sub.getStartedAt(), newEnd, false);
        lifecycleService.evaluateSubscription(sub, newEnd.minusSeconds(75));
        verify(emailService, times(2)).sendSubscriptionRenewalReminderEmail(
                eq("owner@example.com"), eq("Sinh Le"), eq("Essentials"), anyLong(), any());
    }

    @Test
    void expiredSubscription_downgradesToFree_pausesDms_andSendsExpiredEmailOnce() {
        LocalDateTime now = LocalDateTime.now();
        UserSubscription sub = new UserSubscription(
                "sub-exp-1", "user-exp", "plus", BillingCycle.YEARLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(300), now.minusSeconds(5), false
        );

        DeadMansSwitch dms = new DeadMansSwitch();
        dms.setOwnerId("user-exp");
        dms.setStatus("active");

        User owner = new User();
        owner.setId("user-exp");
        owner.setEmail("owner@example.com");
        owner.setFullName("Sinh Le");

        when(subscriptionRepository.findByStatusAndPlanIdInAndAutoRenewFalseAndCurrentPeriodEndsAtIsNotNull(
                eq(SubscriptionStatus.ACTIVE), anyList())).thenReturn(List.of(sub));
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(dmsRepository.findByOwnerId("user-exp")).thenReturn(Optional.of(dms));
        when(userRepository.findById("user-exp")).thenReturn(Optional.of(owner));

        lifecycleService.scanAndProcessSubscriptions();

        assertEquals("free", sub.getPlanId());
        assertEquals(BillingCycle.MONTHLY, sub.getBillingCycle());
        assertEquals(SubscriptionStatus.ACTIVE, sub.getStatus());
        assertNull(sub.getCurrentPeriodEndsAt());
        assertFalse(sub.isAutoRenew());
        assertEquals("paused", dms.getStatus());
        verify(dmsRepository).save(dms);
        verify(emailService, times(1)).sendSubscriptionExpiredToFreeEmail(
                eq("owner@example.com"), eq("Sinh Le"), eq("Yearly Plan"));
        verify(notificationService, times(1)).createNotification(
                eq("user-exp"), anyString(), anyString(), eq("SUBSCRIPTION_EXPIRED_TO_FREE"), anyString(), anyString());
    }

    @Test
    void manualSwitchToFreeWhilePaidPlanActive_isBlockedWithConflict() {
        LocalDateTime now = LocalDateTime.now();
        UserSubscription activePaid = new UserSubscription(
                "sub-1", "user-1", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(30), now.plusSeconds(150), false
        );
        when(subscriptionRepository.findByUserId("user-1")).thenReturn(Optional.of(activePaid));

        BillingException ex = assertThrows(BillingException.class, () ->
                billingService.checkout("user-1", new CheckoutRequest("free", BillingCycle.MONTHLY, null, false)));

        assertEquals(409, ex.getStatus().value());
        assertEquals("essentials", activePaid.getPlanId());
    }

    @Test
    void upgradingFromFreeToPaid_resumesPausedDmsWithFullConfiguredInterval() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 2, 40, 0);
        DeadMansSwitch pausedDms = new DeadMansSwitch("user-resume", 3000, 60); // 50 minutes
        pausedDms.setStatus("paused");
        pausedDms.setLastCheckInAt(now.minusMinutes(40));
        pausedDms.setNextCheckInAt(now.plusMinutes(10)); // stale 10m left before resume

        when(subscriptionRepository.findByUserId("user-resume")).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(dmsRepository.findByOwnerId("user-resume")).thenReturn(Optional.of(pausedDms));

        lifecycleService.activateOrStackPaidSubscription("user-resume", "plus", now);

        assertEquals("active", pausedDms.getStatus());
        assertEquals(now, pausedDms.getLastCheckInAt());
        assertEquals(now.plusSeconds(3000), pausedDms.getNextCheckInAt());
        verify(dmsRepository).save(pausedDms);
    }

    @Test
    void stackingWhilePaid_doesNotResetAlreadyActiveDmsTimer() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 2, 40, 0);
        LocalDateTime originalNextDue = now.plusMinutes(25);
        DeadMansSwitch activeDms = new DeadMansSwitch("user-active", 3000, 60);
        activeDms.setStatus("active");
        activeDms.setNextCheckInAt(originalNextDue);

        UserSubscription existing = new UserSubscription(
                "sub-1", "user-active", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusSeconds(60), now.plusSeconds(120), false
        );

        when(subscriptionRepository.findByUserId("user-active")).thenReturn(Optional.of(existing));
        when(subscriptionRepository.save(any(UserSubscription.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(dmsRepository.findByOwnerId("user-active")).thenReturn(Optional.of(activeDms));

        lifecycleService.activateOrStackPaidSubscription("user-active", "plus", now);

        assertEquals("active", activeDms.getStatus());
        assertEquals(originalNextDue, activeDms.getNextCheckInAt());
        verify(dmsRepository, never()).save(any(DeadMansSwitch.class));
    }
}
