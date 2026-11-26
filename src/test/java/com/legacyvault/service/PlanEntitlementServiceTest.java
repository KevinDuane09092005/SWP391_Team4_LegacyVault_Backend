package com.legacyvault.service;

import com.legacyvault.dto.CreateAssignmentRequest;
import com.legacyvault.dto.DmsConfigRequest;
import com.legacyvault.dto.DmsStatusResponse;
import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.DeadMansSwitch;
import com.legacyvault.entity.SubscriptionStatus;
import com.legacyvault.entity.UserSubscription;
import com.legacyvault.exception.PlanUpgradeRequiredException;
import com.legacyvault.repository.AssetAssignmentRepository;
import com.legacyvault.repository.AssetRepository;
import com.legacyvault.repository.AssignmentBeneficiaryRepository;
import com.legacyvault.repository.CheckInLogRepository;
import com.legacyvault.repository.ContactRepository;
import com.legacyvault.repository.DeadMansSwitchRepository;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlanEntitlementServiceTest {

    @Mock private UserSubscriptionRepository subscriptionRepository;
    @Mock private AssetAssignmentRepository assignmentRepository;
    @Mock private AssignmentBeneficiaryRepository beneficiaryRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private ContactRepository contactRepository;
    @Mock private DeadMansSwitchRepository dmsRepository;
    @Mock private CheckInLogRepository checkInLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private HandoverService handoverService;
    @Mock private EmailService emailService;

    private PlanEntitlementService entitlementService;
    private AssignmentService assignmentService;
    private DmsService dmsService;
    private DmsSchedulerService dmsSchedulerService;

    @BeforeEach
    void setUp() {
        entitlementService = new PlanEntitlementService(subscriptionRepository);
        assignmentService = new AssignmentService(
                assignmentRepository, beneficiaryRepository, assetRepository, contactRepository, entitlementService);
        dmsSchedulerService = new DmsSchedulerService(
                dmsRepository, userRepository, contactRepository, handoverService, emailService, entitlementService);
        dmsService = new DmsService(
                dmsRepository, checkInLogRepository, contactRepository, dmsSchedulerService, entitlementService);
    }

    @Test
    void freeUserWithoutSubscription_isBlockedFromCreatingAssignmentsAndConfiguringDms() {
        when(subscriptionRepository.findByUserId("free-owner")).thenReturn(Optional.empty());

        assertFalse(entitlementService.hasPaidPlanAccess("free-owner"));

        assertThrows(PlanUpgradeRequiredException.class, () ->
                assignmentService.createAssignment("free-owner",
                        new CreateAssignmentRequest("asset-1", "exec-1", "Notes", List.of("ben-1")))
        );

        assertThrows(PlanUpgradeRequiredException.class, () ->
                dmsService.saveOrUpdateConfig("free-owner", new DmsConfigRequest(60, 60))
        );

        assertThrows(PlanUpgradeRequiredException.class, () ->
                dmsService.checkIn("free-owner", "MANUAL_DASHBOARD")
        );
    }

    @Test
    void activeEssentialsAndYearlyPlans_haveFullAccessUntilPeriodEnds() {
        LocalDateTime now = LocalDateTime.now();
        UserSubscription activeEssentials = new UserSubscription(
                "sub-1", "paid-owner-1", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusMinutes(1), now.plusMinutes(10), false);
        UserSubscription activeYearly = new UserSubscription(
                "sub-2", "paid-owner-2", "plus", BillingCycle.YEARLY,
                SubscriptionStatus.ACTIVE, now.minusDays(1), now.plusDays(364), false);
        UserSubscription expiredSub = new UserSubscription(
                "sub-3", "expired-owner", "essentials", BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, now.minusMinutes(10), now.minusSeconds(1), false);

        when(subscriptionRepository.findByUserId("paid-owner-1")).thenReturn(Optional.of(activeEssentials));
        when(subscriptionRepository.findByUserId("paid-owner-2")).thenReturn(Optional.of(activeYearly));
        when(subscriptionRepository.findByUserId("expired-owner")).thenReturn(Optional.of(expiredSub));

        assertTrue(entitlementService.hasPaidPlanAccess("paid-owner-1"));
        assertTrue(entitlementService.hasPaidPlanAccess("paid-owner-2"));
        assertFalse(entitlementService.hasPaidPlanAccess("expired-owner"));
    }

    @Test
    void dmsScheduler_automaticallyPausesSwitchWhenOwnerDropsToFreePlan() {
        when(subscriptionRepository.findByUserId("free-owner")).thenReturn(Optional.empty());

        DeadMansSwitch activeDms = new DeadMansSwitch("free-owner", 60, 60);
        activeDms.setDmsId("dms-free-1");
        activeDms.setStatus("active");
        activeDms.setNextCheckInAt(LocalDateTime.now().minusMinutes(5));

        dmsSchedulerService.evaluateSingleDms(activeDms, LocalDateTime.now());

        assertEquals("paused", activeDms.getStatus());
        verify(dmsRepository, times(1)).save(activeDms);
        verifyNoInteractions(handoverService, emailService);
    }

    @Test
    void getDmsStatusOnFreePlan_doesNotCreateActiveTimerAndPausesExistingSwitch() {
        when(subscriptionRepository.findByUserId("free-owner")).thenReturn(Optional.empty());
        when(dmsRepository.findByOwnerId("free-owner")).thenReturn(Optional.empty());

        DmsStatusResponse emptyRes = dmsService.getDmsStatus("free-owner");
        assertEquals("paused", emptyRes.getStatus());
        assertNull(emptyRes.getDmsId());
        verify(dmsRepository, never()).save(any());
    }
}
