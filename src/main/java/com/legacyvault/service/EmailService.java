package com.legacyvault.service;

public interface EmailService {
    void sendOtpEmail(String toEmail, String otpCode);
    void sendInvitationEmail(String toEmail, String contactName, String ownerName);
    default void sendContactInvitationEmail(String toEmail, String contactName, String ownerName,
                                            String relationship, String expectedRole, String contactId) {
        sendInvitationEmail(toEmail, contactName, ownerName);
    }
    void sendDmsWarningEmail(String toEmail, String ownerName, int daysLeft);
    void sendDmsGracePeriodEmail(String toEmail, String recipientName, String ownerName, int graceDaysLeft, boolean isOwner);
    void sendHandoverTriggeredNotice(String toEmail, String executorName, String ownerName, String caseNumber);
    void sendHandoverAccessCodeEmail(String toEmail, String beneficiaryName, String ownerName, String caseNumber, String accessCode);

    /**
     * Gửi thông báo đến Executor sau khi hồ sơ được phê duyệt pháp lý.
     * Nội dung bao gồm: mã hồ sơ bàn giao và thông tin người thụ hưởng.
     * Người thụ hưởng KHÔNG nhận mail này ở bước này.
     */
    void sendVerificationApprovedToExecutor(String executorEmail, String executorName,
                                            String caseNumber, String beneficiaryEmail, String beneficiaryName);

    /**
     * Gửi thông báo đến Executor sau khi hồ sơ bị từ chối thẩm định pháp lý.
     * Nội dung bao gồm: mã hồ sơ, lý do từ chối (reason) và mã lý do (reasonCode).
     */
    void sendVerificationRejectedToExecutor(String executorEmail, String executorName,
                                            String caseNumber, String reason, String reasonCode);

    default void sendSubscriptionRenewalReminderEmail(String toEmail, String ownerName,
                                                      String planDisplayName, long secondsRemaining,
                                                      java.time.LocalDateTime expiresAt) {
    }

    default void sendSubscriptionExpiredToFreeEmail(String toEmail, String ownerName,
                                                    String expiredPlanDisplayName) {
    }
}
