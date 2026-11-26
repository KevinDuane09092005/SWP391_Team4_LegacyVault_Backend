package com.legacyvault.service;

import com.legacyvault.dto.CheckInLogDto;
import com.legacyvault.dto.CheckInResponse;
import com.legacyvault.dto.DmsConfigRequest;
import com.legacyvault.dto.DmsStatusResponse;
import com.legacyvault.entity.CheckInLog;
import com.legacyvault.entity.Contact;
import com.legacyvault.entity.DeadMansSwitch;
import com.legacyvault.repository.CheckInLogRepository;
import com.legacyvault.repository.ContactRepository;
import com.legacyvault.repository.DeadMansSwitchRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class DmsService {

    private final DeadMansSwitchRepository dmsRepository;
    private final CheckInLogRepository checkInLogRepository;
    private final ContactRepository contactRepository;
    private final DmsSchedulerService dmsSchedulerService;
    private final PlanEntitlementService planEntitlementService;

    public DmsService(DeadMansSwitchRepository dmsRepository,
                      CheckInLogRepository checkInLogRepository,
                      ContactRepository contactRepository) {
        this(dmsRepository, checkInLogRepository, contactRepository, null, null);
    }

    public DmsService(DeadMansSwitchRepository dmsRepository,
                      CheckInLogRepository checkInLogRepository,
                      ContactRepository contactRepository,
                      DmsSchedulerService dmsSchedulerService) {
        this(dmsRepository, checkInLogRepository, contactRepository, dmsSchedulerService, null);
    }

    @Autowired
    public DmsService(DeadMansSwitchRepository dmsRepository,
                      CheckInLogRepository checkInLogRepository,
                      ContactRepository contactRepository,
                      DmsSchedulerService dmsSchedulerService,
                      PlanEntitlementService planEntitlementService) {
        this.dmsRepository = dmsRepository;
        this.checkInLogRepository = checkInLogRepository;
        this.contactRepository = contactRepository;
        this.dmsSchedulerService = dmsSchedulerService;
        this.planEntitlementService = planEntitlementService;
    }

    private boolean hasPaidAccess(String ownerId) {
        return planEntitlementService == null || planEntitlementService.hasPaidPlanAccess(ownerId);
    }

    private void requirePaidAccess(String ownerId) {
        if (planEntitlementService != null) {
            planEntitlementService.requirePaidPlanForDms(ownerId);
        }
    }

    @Transactional
    public DmsStatusResponse getDmsStatus(String ownerId) {
        boolean paidAccess = hasPaidAccess(ownerId);
        if (!paidAccess) {
            DeadMansSwitch existing = dmsRepository.findByOwnerId(ownerId).orElse(null);
            if (existing == null) {
                DmsStatusResponse lockedEmpty = new DmsStatusResponse();
                lockedEmpty.setOwnerId(ownerId);
                lockedEmpty.setStatus("paused");
                lockedEmpty.setCheckInIntervalSeconds(60);
                lockedEmpty.setGracePeriodSeconds(60);
                lockedEmpty.setCheckInIntervalDays(60);
                lockedEmpty.setGracePeriodDays(60);
                lockedEmpty.setSecondsRemaining(0);
                lockedEmpty.setDaysRemaining(0);
                lockedEmpty.setGracePeriodSecondsRemaining(0);
                lockedEmpty.setGracePeriodDaysRemaining(0);
                return lockedEmpty;
            }
            if (!"paused".equalsIgnoreCase(existing.getStatus())
                    && !"triggered".equalsIgnoreCase(existing.getStatus())) {
                existing.setStatus("paused");
                existing = dmsRepository.save(existing);
            }
            return buildStatusResponse(existing);
        }

        DeadMansSwitch dms = dmsRepository.findByOwnerId(ownerId)
                .orElseGet(() -> {
                    DeadMansSwitch defaultDms = new DeadMansSwitch(ownerId, 60, 60);
                    return dmsRepository.save(defaultDms);
                });

        // Tự động chuyển đổi các bản ghi cấu hình test cũ (30s/50s hoặc 60s/120s) sang mặc định kiểm thử mới (60s/60s)
        if (applyLegacyTestDefaultMigration(dms)) {
            if (dms.getLastCheckInAt() != null) {
                dms.setNextCheckInAt(dms.getLastCheckInAt().plusSeconds(60));
            }
            dms = dmsRepository.save(dms);
        }

        if (dmsSchedulerService != null
                && !"triggered".equalsIgnoreCase(dms.getStatus())
                && !"paused".equalsIgnoreCase(dms.getStatus())) {
            dmsSchedulerService.evaluateSingleDms(dms, LocalDateTime.now());
        }

        return buildStatusResponse(dms);
    }

    @Transactional
    public DmsStatusResponse saveOrUpdateConfig(String ownerId, DmsConfigRequest request) {
        requirePaidAccess(ownerId);
        Integer interval = request.getCheckInIntervalSeconds();
        Integer grace = request.getGracePeriodSeconds();

        if (interval == null || interval < 1) {
            throw new IllegalArgumentException("Check-in interval must be at least 1 second");
        }
        if (grace == null || grace < 0) {
            throw new IllegalArgumentException("Grace period must be at least 0 seconds");
        }

        DeadMansSwitch dms = dmsRepository.findByOwnerId(ownerId)
                .orElseGet(() -> new DeadMansSwitch(ownerId, interval, grace));

        dms.setCheckInIntervalSeconds(interval);
        dms.setGracePeriodSeconds(grace);

        // Reset lastCheckInAt về thời điểm lưu cấu hình mới để chu kỳ mới không bị hết hạn ngay lập tức
        LocalDateTime now = LocalDateTime.now();
        dms.setLastCheckInAt(now);
        dms.setNextCheckInAt(now.plusSeconds(interval));

        if (!"triggered".equalsIgnoreCase(dms.getStatus())) {
            dms.setStatus("active");
        }

        DeadMansSwitch saved = dmsRepository.save(dms);
        return buildStatusResponse(saved);
    }

    @Transactional
    public CheckInResponse checkIn(String ownerId, String checkInType) {
        requirePaidAccess(ownerId);
        DeadMansSwitch dms = dmsRepository.findByOwnerId(ownerId)
                .orElseGet(() -> new DeadMansSwitch(ownerId, 60, 60));

        applyLegacyTestDefaultMigration(dms);

        LocalDateTime now = LocalDateTime.now();
        dms.setLastCheckInAt(now);
        dms.setNextCheckInAt(now.plusSeconds(dms.getCheckInIntervalSeconds()));
        dms.setStatus("active");
        DeadMansSwitch saved = dmsRepository.save(dms);

        String type = checkInType != null ? checkInType : "MANUAL_DASHBOARD";
        CheckInLog log = new CheckInLog(saved.getDmsId(), ownerId, type);
        checkInLogRepository.save(log);

        return new CheckInResponse(
                true,
                "Heartbeat confirmed. Timer has been reset to active state.",
                saved.getStatus(),
                saved.getLastCheckInAt(),
                saved.getNextCheckInAt()
        );
    }

    @Transactional
    public CheckInResponse emergencyCheckIn(String ownerId) {
        return checkIn(ownerId, "EMERGENCY_RESTORE");
    }

    @Transactional(readOnly = true)
    public List<CheckInLogDto> getAuditLogs(String ownerId) {
        List<CheckInLog> logs = checkInLogRepository.findByOwnerIdOrderByRecordedAtDesc(ownerId);
        return logs.stream()
                .map(log -> new CheckInLogDto(
                        log.getLogId(),
                        log.getDmsId(),
                        log.getCheckInType(),
                        log.getStatus(),
                        log.getRecordedAt()
                ))
                .collect(Collectors.toList());
    }

    private DmsStatusResponse buildStatusResponse(DeadMansSwitch dms) {
        DmsStatusResponse response = new DmsStatusResponse();
        response.setDmsId(dms.getDmsId());
        response.setOwnerId(dms.getOwnerId());
        response.setCheckInIntervalSeconds(dms.getCheckInIntervalSeconds());
        response.setGracePeriodSeconds(dms.getGracePeriodSeconds());
        response.setCheckInIntervalDays(dms.getCheckInIntervalSeconds());
        response.setGracePeriodDays(dms.getGracePeriodSeconds());
        response.setLastCheckInAt(dms.getLastCheckInAt());
        response.setNextCheckInAt(dms.getNextCheckInAt());

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime nextDue = dms.getNextCheckInAt();
        LocalDateTime graceDeadline = nextDue != null ? nextDue.plusSeconds(dms.getGracePeriodSeconds()) : now;

        String currentStatus = dms.getStatus();
        if (!"triggered".equalsIgnoreCase(currentStatus) && !"paused".equalsIgnoreCase(currentStatus)) {
            if (nextDue != null && now.isAfter(graceDeadline)) {
                currentStatus = "triggered";
            } else if (nextDue != null && now.isAfter(nextDue)) {
                currentStatus = "grace_period";
            } else if (nextDue != null && now.isAfter(nextDue.minusSeconds(
                    dms.getCheckInIntervalSeconds() < 180
                            ? Math.min(20, Math.max(10, dms.getCheckInIntervalSeconds() / 3))
                            : Math.min(3 * 86400L, Math.max(60L, dms.getCheckInIntervalSeconds() / 3))))) {
                currentStatus = "due_soon";
            } else {
                currentStatus = "active";
            }
        }
        response.setStatus(currentStatus);

        if (!"paused".equalsIgnoreCase(currentStatus) && nextDue != null && nextDue.isAfter(now)) {
            Duration remaining = Duration.between(now, nextDue);
            response.setSecondsRemaining(Math.max(0, remaining.getSeconds()));
            response.setDaysRemaining(Math.max(0, remaining.toDays()));
        } else {
            response.setSecondsRemaining(0);
            response.setDaysRemaining(0);
        }

        if (!"paused".equalsIgnoreCase(currentStatus) && nextDue != null && now.isAfter(nextDue) && graceDeadline.isAfter(now)) {
            Duration graceRemaining = Duration.between(now, graceDeadline);
            response.setGracePeriodSecondsRemaining(Math.max(0, graceRemaining.getSeconds()));
            response.setGracePeriodDaysRemaining(Math.max(0, graceRemaining.toDays()));
        } else {
            response.setGracePeriodSecondsRemaining(0);
            response.setGracePeriodDaysRemaining(0);
        }

        List<Contact> verifiedExecutors = contactRepository.findByOwnerIdAndIsExecutorTrue(dms.getOwnerId())
                .stream()
                .filter(c -> "verified".equalsIgnoreCase(c.getStatus()))
                .collect(Collectors.toList());
        if (!verifiedExecutors.isEmpty()) {
            Contact executor = verifiedExecutors.get(0);
            response.setExecutorName(executor.getFullName());
            response.setExecutorEmail(executor.getEmail());
        }

        return response;
    }

    /**
     * Migrates legacy testing-mode defaults (30s/50s or 60s/120s) to the current 60s/60s test default.
     */
    private boolean applyLegacyTestDefaultMigration(DeadMansSwitch dms) {
        int interval = dms.getCheckInIntervalSeconds();
        int grace = dms.getGracePeriodSeconds();
        if ((interval == 30 && grace == 50) || (interval == 60 && grace == 120)) {
            dms.setCheckInIntervalSeconds(60);
            dms.setGracePeriodSeconds(60);
            return true;
        }
        return false;
    }
}
