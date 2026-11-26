package com.legacyvault.service;

import com.legacyvault.entity.SubscriptionStatus;
import com.legacyvault.entity.UserSubscription;
import com.legacyvault.exception.PlanUpgradeRequiredException;
import com.legacyvault.repository.UserSubscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

@Service
public class PlanEntitlementService {

    private static final Set<String> PAID_PLAN_IDS = Set.of("essentials", "plus");

    private final UserSubscriptionRepository subscriptionRepository;

    public PlanEntitlementService(UserSubscriptionRepository subscriptionRepository) {
        this.subscriptionRepository = subscriptionRepository;
    }

    @Transactional(readOnly = true)
    public boolean hasPaidPlanAccess(String userId) {
        if (userId == null || userId.isBlank()) {
            return false;
        }
        Optional<UserSubscription> subOpt = subscriptionRepository.findByUserId(userId.trim());
        if (subOpt.isEmpty()) {
            return false;
        }
        UserSubscription sub = subOpt.get();
        String planId = sub.getPlanId() != null ? sub.getPlanId().trim().toLowerCase() : "free";
        if (!PAID_PLAN_IDS.contains(planId)) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
            return sub.getCurrentPeriodEndsAt() == null || sub.getCurrentPeriodEndsAt().isAfter(now);
        }
        if (sub.getStatus() == SubscriptionStatus.PAST_DUE) {
            return sub.getGracePeriodEndsAt() != null && sub.getGracePeriodEndsAt().isAfter(now);
        }
        return false;
    }

    @Transactional(readOnly = true)
    public void requirePaidPlanForAssignments(String userId) {
        if (!hasPaidPlanAccess(userId)) {
            throw new PlanUpgradeRequiredException(
                    "Tính năng Phân bổ di sản (Assignments) chỉ dành cho gói Essentials hoặc Yearly Plan. Vui lòng nâng cấp gói để sử dụng."
            );
        }
    }

    @Transactional(readOnly = true)
    public void requirePaidPlanForDms(String userId) {
        if (!hasPaidPlanAccess(userId)) {
            throw new PlanUpgradeRequiredException(
                    "Tính năng Công tắc sinh tử (Dead Man's Switch) chỉ dành cho gói Essentials hoặc Yearly Plan. Vui lòng nâng cấp gói để sử dụng."
            );
        }
    }
}
