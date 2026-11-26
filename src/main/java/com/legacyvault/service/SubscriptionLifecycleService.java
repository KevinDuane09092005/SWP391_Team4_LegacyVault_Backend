package com.legacyvault.service;

import com.legacyvault.config.SepayProperties;
import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.DeadMansSwitch;
import com.legacyvault.entity.SubscriptionStatus;
import com.legacyvault.entity.User;
import com.legacyvault.entity.UserSubscription;
import com.legacyvault.repository.DeadMansSwitchRepository;
import com.legacyvault.repository.UserRepository;
import com.legacyvault.repository.UserSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SubscriptionLifecycleService {

    private static final Logger logger = LoggerFactory.getLogger(SubscriptionLifecycleService.class);
    private static final List<String> PAID_PLAN_IDS = List.of("essentials", "plus");

    private final UserSubscriptionRepository subscriptionRepository;
    private final UserRepository userRepository;
    private final DeadMansSwitchRepository dmsRepository;
    private final SepayProperties sepayProperties;
    private final EmailService emailService;
    private final NotificationService notificationService;

    private final Set<String> sentRenewalWarnings = ConcurrentHashMap.newKeySet();
    private final Set<String> sentExpiredNotices = ConcurrentHashMap.newKeySet();

    public SubscriptionLifecycleService(
            UserSubscriptionRepository subscriptionRepository,
            UserRepository userRepository,
            DeadMansSwitchRepository dmsRepository,
            SepayProperties sepayProperties,
            EmailService emailService,
            NotificationService notificationService
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.userRepository = userRepository;
        this.dmsRepository = dmsRepository;
        this.sepayProperties = sepayProperties;
        this.emailService = emailService;
        this.notificationService = notificationService;
    }

    public static String displayPlanName(String planId) {
        if ("plus".equalsIgnoreCase(planId)) {
            return "Yearly Plan";
        }
        if ("essentials".equalsIgnoreCase(planId)) {
            return "Essentials";
        }
        return "Free";
    }

    public long durationSecondsForPlan(String planId) {
        if ("plus".equalsIgnoreCase(planId)) {
            return Math.max(10L, sepayProperties.getPlusDurationSeconds());
        }
        return Math.max(10L, sepayProperties.getEssentialsDurationSeconds());
    }

    /**
     * Activates or stacks time onto an existing active paid subscription without losing remaining seconds.
     * - Buying Essentials adds essentialsDurationSeconds (3m demo / 30d prod).
     * - Buying Yearly Plan (plus) adds plusDurationSeconds (5m demo / 365d prod).
     * - If either the current active plan or newly purchased plan is "plus" (Yearly Plan), keeps "plus" tier.
     */
    @Transactional
    public UserSubscription activateOrStackPaidSubscription(String userId, String purchasedPlanId, LocalDateTime now) {
        long addedSeconds = durationSecondsForPlan(purchasedPlanId);
        UserSubscription existing = subscriptionRepository.findByUserId(userId).orElse(null);

        boolean hasRemainingPaidTime = existing != null
                && existing.getPlanId() != null
                && PAID_PLAN_IDS.contains(existing.getPlanId().trim().toLowerCase())
                && existing.getStatus() == SubscriptionStatus.ACTIVE
                && existing.getCurrentPeriodEndsAt() != null
                && existing.getCurrentPeriodEndsAt().isAfter(now);

        LocalDateTime baseEnd = hasRemainingPaidTime ? existing.getCurrentPeriodEndsAt() : now;
        LocalDateTime newPeriodEnd = baseEnd.plusSeconds(addedSeconds);
        LocalDateTime startedAt = (hasRemainingPaidTime && existing.getStartedAt() != null)
                ? existing.getStartedAt()
                : now;

        boolean becomesYearlyTier = "plus".equalsIgnoreCase(purchasedPlanId)
                || (hasRemainingPaidTime && "plus".equalsIgnoreCase(existing.getPlanId()));
        String effectivePlanId = becomesYearlyTier ? "plus" : "essentials";
        BillingCycle effectiveCycle = becomesYearlyTier ? BillingCycle.YEARLY : BillingCycle.MONTHLY;

        UserSubscription target = existing != null
                ? existing
                : new UserSubscription(
                        UUID.randomUUID().toString(),
                        userId,
                        effectivePlanId,
                        effectiveCycle,
                        SubscriptionStatus.ACTIVE,
                        startedAt,
                        newPeriodEnd,
                        false
                );

        boolean preserveAutoRenew = hasRemainingPaidTime && existing.isAutoRenew();
        target.activate(effectivePlanId, effectiveCycle, startedAt, newPeriodEnd, preserveAutoRenew);
        UserSubscription saved = subscriptionRepository.save(target);
        resumePausedOwnerDmsQuietly(userId, now);
        return saved;
    }

    @Transactional
    public void scanAndProcessSubscriptions() {
        LocalDateTime now = LocalDateTime.now();
        List<UserSubscription> candidates = subscriptionRepository
                .findByStatusAndPlanIdInAndAutoRenewFalseAndCurrentPeriodEndsAtIsNotNull(
                        SubscriptionStatus.ACTIVE, PAID_PLAN_IDS);

        long warningThresholdSeconds = Math.max(5L, sepayProperties.getRenewalWarningSeconds());

        for (UserSubscription sub : candidates) {
            evaluateSingleSubscription(sub, now, warningThresholdSeconds);
        }
    }

    @Transactional
    public UserSubscription evaluateSubscription(UserSubscription sub, LocalDateTime now) {
        long warningThresholdSeconds = Math.max(5L, sepayProperties.getRenewalWarningSeconds());
        return evaluateSingleSubscription(sub, now, warningThresholdSeconds);
    }

    @Transactional
    public UserSubscription evaluateSingleSubscription(UserSubscription sub, LocalDateTime now, long warningThresholdSeconds) {
        if (sub == null || sub.isAutoRenew() || sub.getCurrentPeriodEndsAt() == null) {
            return sub;
        }
        String rawPlanId = sub.getPlanId() != null ? sub.getPlanId().trim().toLowerCase() : "free";
        if (!PAID_PLAN_IDS.contains(rawPlanId) || sub.getStatus() != SubscriptionStatus.ACTIVE) {
            return sub;
        }

        LocalDateTime periodEnd = sub.getCurrentPeriodEndsAt();
        String cycleIdentity = (sub.getSubscriptionId() != null ? sub.getSubscriptionId() : sub.getUserId())
                + ":" + periodEnd.truncatedTo(ChronoUnit.SECONDS);

        // 1. Period has ended -> Downgrade back to Free plan, pause DMS, and notify once
        if (!periodEnd.isAfter(now)) {
            String expiredPlanName = displayPlanName(rawPlanId);
            sub.downgradeToFree(now);
            UserSubscription saved = subscriptionRepository.save(sub);

            pauseOwnerDmsQuietly(sub.getUserId());

            if (sentExpiredNotices.add(cycleIdentity)) {
                sendExpiredNoticeQuietly(sub.getUserId(), expiredPlanName);
            }
            logger.info("Subscription for user {} ({}) expired and downgraded to Free plan.", sub.getUserId(), expiredPlanName);
            return saved;
        }

        // 2. Approaching expiration (<= warningThresholdSeconds remaining) -> Send renewal reminder email once
        long secondsRemaining = Duration.between(now, periodEnd).getSeconds();
        if (secondsRemaining > 0 && secondsRemaining <= warningThresholdSeconds) {
            if (sentRenewalWarnings.add(cycleIdentity)) {
                String planName = displayPlanName(rawPlanId);
                sendRenewalReminderQuietly(sub.getUserId(), planName, secondsRemaining, periodEnd);
                logger.info("Sent renewal reminder for user {} ({}, {}s remaining).",
                        sub.getUserId(), planName, secondsRemaining);
            }
        }
        return sub;
    }

    private void pauseOwnerDmsQuietly(String userId) {
        if (dmsRepository == null || userId == null) {
            return;
        }
        try {
            dmsRepository.findByOwnerId(userId).ifPresent(dms -> {
                if (!"paused".equalsIgnoreCase(dms.getStatus())
                        && !"triggered".equalsIgnoreCase(dms.getStatus())) {
                    dms.setStatus("paused");
                    dmsRepository.save(dms);
                }
            });
        } catch (Exception ex) {
            logger.warn("Failed to pause DMS when downgrading user {} to Free: {}", userId, ex.getMessage());
        }
    }

    private void resumePausedOwnerDmsQuietly(String userId, LocalDateTime now) {
        if (dmsRepository == null || userId == null) {
            return;
        }
        try {
            dmsRepository.findByOwnerId(userId).ifPresent(dms -> {
                if ("paused".equalsIgnoreCase(dms.getStatus())) {
                    int intervalSec = Math.max(1, dms.getCheckInIntervalSeconds());
                    dms.setStatus("active");
                    dms.setLastCheckInAt(now);
                    dms.setNextCheckInAt(now.plusSeconds(intervalSec));
                    dmsRepository.save(dms);
                    logger.info("Resumed paused DMS {} for owner {} with fresh {}s interval after paid plan activation.",
                            dms.getDmsId(), userId, intervalSec);
                }
            });
        } catch (Exception ex) {
            logger.warn("Failed to resume paused DMS when activating paid plan for user {}: {}", userId, ex.getMessage());
        }
    }

    private void sendRenewalReminderQuietly(String userId, String planName, long secondsRemaining, LocalDateTime periodEnd) {
        try {
            if (notificationService != null) {
                notificationService.createNotification(
                        userId,
                        "Gói " + planName + " sắp hết hạn",
                        "Gói " + planName + " của bạn sẽ hết hạn sau khoảng " + Math.max(1, secondsRemaining)
                                + " giây. Gia hạn ngay để cộng dồn thời gian và giữ mở khóa Assignments & Dead Man's Switch.",
                        "SUBSCRIPTION_EXPIRING_SOON",
                        "Action required",
                        "/dashboard/owner/billing"
                );
            }
            if (userRepository != null && emailService != null) {
                User owner = userRepository.findById(userId).orElse(null);
                if (owner != null && owner.getEmail() != null && !owner.getEmail().isBlank()) {
                    emailService.sendSubscriptionRenewalReminderEmail(
                            owner.getEmail(), owner.getFullName(), planName, secondsRemaining, periodEnd);
                }
            }
        } catch (Exception ex) {
            logger.warn("Failed to send renewal reminder for user {}: {}", userId, ex.getMessage());
        }
    }

    private void sendExpiredNoticeQuietly(String userId, String expiredPlanName) {
        try {
            if (notificationService != null) {
                notificationService.createNotification(
                        userId,
                        "Đã chuyển về gói Miễn phí (Free)",
                        "Gói " + expiredPlanName + " của bạn đã hết hạn và tài khoản đã chuyển về gói Miễn phí. Dữ liệu bàn giao vẫn được bảo lưu an toàn.",
                        "SUBSCRIPTION_EXPIRED_TO_FREE",
                        "Info",
                        "/dashboard/owner/billing"
                );
            }
            if (userRepository != null && emailService != null) {
                User owner = userRepository.findById(userId).orElse(null);
                if (owner != null && owner.getEmail() != null && !owner.getEmail().isBlank()) {
                    emailService.sendSubscriptionExpiredToFreeEmail(
                            owner.getEmail(), owner.getFullName(), expiredPlanName);
                }
            }
        } catch (Exception ex) {
            logger.warn("Failed to send expiration notice for user {}: {}", userId, ex.getMessage());
        }
    }
}
