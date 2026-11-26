package com.legacyvault.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:noreply@legacyvault.com}")
    private String fromEmail;

    @Value("${app.backend-url:http://localhost:8080}")
    private String backendBaseUrl;

    @Value("${app.frontend-url:http://localhost:5173}")
    private String frontendBaseUrl;

    public EmailServiceImpl(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    private String getFrontendDmsUrl() {
        String base = (frontendBaseUrl != null && !frontendBaseUrl.isBlank()) ? frontendBaseUrl.trim() : "http://localhost:5173";
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/dashboard/owner/dms";
    }

    @Override
    public void sendOtpEmail(String toEmail, String otpCode) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject("[LegacyVault] Mã xác thực OTP tài khoản");
            message.setText("Xin chào,\n\n"
                    + "Mã xác thực OTP của bạn cho hệ thống LegacyVault là: " + otpCode + "\n\n"
                    + "Mã này có hiệu lực trong vòng 5 phút.\n"
                    + "Vui lòng không chia sẻ mã này cho bất kỳ ai.\n\n"
                    + "Trân trọng,\n"
                    + "Đội ngũ bảo mật LegacyVault");

            mailSender.send(message);
            logger.info("Đã gửi email chứa OTP thành công tới: {}", toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email tới {}: {}. (Mã OTP phục vụ dev/test: {})",
                    toEmail, e.getMessage(), otpCode);
        }
    }

    @Async
    @Override
    public void sendInvitationEmail(String toEmail, String contactName, String ownerName) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject("[LegacyVault] Lời mời tham gia bảo vệ di sản từ "
                    + (ownerName != null ? ownerName : "người thân"));
            message.setText("Xin chào " + (contactName != null ? contactName : "bạn") + ",\n\n"
                    + (ownerName != null ? ownerName : "Một người dùng")
                    + " đã thêm bạn vào danh bạ bảo vệ di sản số đáng tin cậy trên hệ thống LegacyVault.\n\n"
                    + "Vui lòng đăng ký tài khoản tại LegacyVault bằng email này để kích hoạt trạng thái xác thực và nhận các thông báo quan trọng.\n\n"
                    + "Trân trọng,\n"
                    + "Đội ngũ LegacyVault");

            mailSender.send(message);
            logger.info("Đã gửi email mời tham gia thành công tới: {}", toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi thư mời tới {}: {}", toEmail, e.getMessage());
        }
    }

        @Async
    @Override
    public void sendContactInvitationEmail(String toEmail, String contactName, String ownerName,
                                           String relationship, String expectedRole, String contactId) {
        String safeContactName = contactName != null ? contactName : "bạn";
        String safeOwnerName = ownerName != null ? ownerName : "Chủ tài sản";
        String safeRelationship = relationship != null ? relationship : "Người thân";
        String safeRole = expectedRole != null ? expectedRole : "Beneficiary";
        String baseUrl = (backendBaseUrl != null && !backendBaseUrl.isBlank()) ? backendBaseUrl : "http://localhost:8080";
        String acceptUrl = baseUrl + "/api/v1/contacts/invitation/" + contactId + "/respond?decision=accept";

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            if (mimeMessage == null) {
                sendInvitationEmail(toEmail, contactName, ownerName);
                return;
            }
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
            helper.setFrom(fromEmail != null ? fromEmail : "noreply@legacyvault.com");
            helper.setTo(toEmail);
            helper.setSubject("[LegacyVault] Lời mời trở thành Người liên hệ tin cậy từ " + safeOwnerName);

            String html = """
                    <div style="font-family: 'Segoe UI', Arial, sans-serif; max-width: 600px; margin: 0 auto; background: #0f172a; color: #f8fafc; border-radius: 12px; overflow: hidden; border: 1px solid #1e293b;">
                      <div style="background: #10b981; padding: 20px 28px; color: #052e16;">
                        <h2 style="margin: 0; font-size: 20px;">LegacyVault — Xác nhận Người liên hệ tin cậy</h2>
                      </div>
                      <div style="padding: 28px;">
                        <p style="font-size: 16px; line-height: 1.6; margin-top: 0;">Xin chào <strong>%s</strong>,</p>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          <strong>%s</strong> vừa thêm bạn vào danh bạ Người liên hệ tin cậy (Trusted Contact) trên hệ thống bảo vệ di sản số <strong>LegacyVault</strong>.
                        </p>
                        <div style="background: #1e293b; border-radius: 8px; padding: 16px; margin: 20px 0; font-size: 14px; line-height: 1.8;">
                          <div>• <strong>Người mời:</strong> %s</div>
                          <div>• <strong>Mối quan hệ:</strong> %s</div>
                          <div>• <strong>Vai trò chỉ định:</strong> %s</div>
                        </div>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          Để xác nhận đồng ý tham gia vào danh bạ liên hệ của <strong>%s</strong>, vui lòng nhấp vào đường liên kết bên dưới:
                        </p>
                        <div style="margin: 20px 0; padding: 14px 18px; background: #1e293b; border-radius: 8px; border: 1px solid #334155; word-break: break-all;">
                          <a href="%s" style="color: #38bdf8; font-size: 15px; font-weight: 600; text-decoration: underline;">%s</a>
                        </div>
                        <p style="font-size: 13px; color: #94a3b8; margin-top: 24px; border-top: 1px solid #1e293b; padding-top: 16px; line-height: 1.5;">
                          Nếu bạn không quen biết người gửi hoặc không muốn nhận lời mời này, bạn chỉ cần bỏ qua email này.<br/><br/>
                          Trân trọng,<br/>
                          <strong>Đội ngũ LegacyVault</strong>
                        </p>
                      </div>
                    </div>
                    """.formatted(
                    safeContactName,
                    safeOwnerName,
                    safeOwnerName,
                    safeRelationship,
                    safeRole,
                    safeOwnerName,
                    acceptUrl,
                    acceptUrl
            );

            helper.setText(html, true);
            mailSender.send(mimeMessage);
            logger.info("Đã gửi email xác nhận liên hệ (HTML) thành công tới: {}", toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email xác nhận liên hệ tới {}: {}", toEmail, e.getMessage());
        }
    }

    @Async
    @Override
    public void sendDmsWarningEmail(String toEmail, String ownerName, int daysLeft) {
        String safeOwnerName = ownerName != null ? ownerName : "Chủ tài khoản";
        String dmsUrl = getFrontendDmsUrl();
        String subject = "[LegacyVault] Cảnh báo: Sắp hết thời gian Check-in Dead Man's Switch";
        String timeNoticePlain = daysLeft > 0
                ? "Chu kỳ điểm danh an toàn Dead Man's Switch của bạn sắp kết thúc (còn khoảng " + daysLeft + " ngày).\n\n"
                : "Thời gian điểm danh định kỳ (Check-in Interval) trên công tắc an toàn Dead Man's Switch của bạn sắp kết thúc.\n\n";
        String plainText = "Xin chào " + safeOwnerName + ",\n\n"
                + timeNoticePlain
                + "Vui lòng truy cập trang Dead Man's Switch theo đường dẫn dưới đây và nhấn nút Check-in để xác nhận bạn vẫn an toàn:\n"
                + dmsUrl + "\n\n"
                + "Trân trọng,\n"
                + "Đội ngũ bảo mật LegacyVault";

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            if (mimeMessage == null) {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(fromEmail);
                message.setTo(toEmail);
                message.setSubject(subject);
                message.setText(plainText);
                mailSender.send(message);
                logger.info("Đã gửi email cảnh báo sắp hết hạn Check-in Interval tới: {}", toEmail);
                return;
            }

            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
            helper.setFrom(fromEmail != null ? fromEmail : "noreply@legacyvault.com");
            helper.setTo(toEmail);
            helper.setSubject(subject);

            String timeNoticeHtml = daysLeft > 0
                    ? "Thời gian điểm danh định kỳ (<strong>Check-in Interval</strong>) trên công tắc an toàn <strong>Dead Man's Switch</strong> của bạn sắp kết thúc (còn khoảng <strong>" + daysLeft + " ngày</strong>)."
                    : "Thời gian điểm danh định kỳ (<strong>Check-in Interval</strong>) trên công tắc an toàn <strong>Dead Man's Switch</strong> của bạn sắp kết thúc.";

            String html = """
                    <div style="font-family: 'Segoe UI', Arial, sans-serif; max-width: 600px; margin: 0 auto; background: #0f172a; color: #f8fafc; border-radius: 12px; overflow: hidden; border: 1px solid #1e293b;">
                      <div style="background: #f59e0b; padding: 20px 28px; color: #0f172a;">
                        <h2 style="margin: 0; font-size: 20px;">LegacyVault — Nhắc nhở Check-in Dead Man's Switch</h2>
                      </div>
                      <div style="padding: 28px;">
                        <p style="font-size: 16px; line-height: 1.6; margin-top: 0;">Xin chào <strong>%s</strong>,</p>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          %s
                        </p>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          Vui lòng nhấn vào nút bên dưới để chuyển đến trang <strong>Dead Man's Switch</strong> và thực hiện <strong>Check-in</strong> xác nhận bạn vẫn an toàn:
                        </p>
                        <div style="margin: 28px 0; text-align: center;">
                          <a href="%s" style="display: inline-block; background: #f59e0b; color: #0f172a; font-weight: 700; text-decoration: none; padding: 13px 26px; border-radius: 8px; font-size: 15px;">
                            Vào trang Dead Man's Switch để Check-in
                          </a>
                        </div>
                        <p style="font-size: 12px; color: #94a3b8; margin-top: 24px; border-top: 1px solid #1e293b; padding-top: 16px;">
                          Hoặc truy cập trực tiếp đường dẫn sau:<br/>
                          <a href="%s" style="color: #38bdf8;">%s</a>
                        </p>
                      </div>
                    </div>
                    """.formatted(safeOwnerName, timeNoticeHtml, dmsUrl, dmsUrl, dmsUrl);

            helper.setText(html, true);
            mailSender.send(mimeMessage);
            logger.info("Đã gửi email cảnh báo sắp hết hạn Check-in Interval (HTML) tới: {}", toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email cảnh báo DMS tới {}: {}", toEmail, e.getMessage());
        }
    }

    @Async
    @Override
    public void sendDmsGracePeriodEmail(String toEmail, String recipientName, String ownerName, int graceDaysLeft,
            boolean isOwner) {
        String safeRecipient = recipientName != null ? recipientName : (isOwner ? "Chủ tài khoản" : "Người thi hành");
        String safeOwner = ownerName != null ? ownerName : "Chủ tài khoản";
        String dmsUrl = getFrontendDmsUrl();

        try {
            if (isOwner) {
                String subject = "[LegacyVault] KHẨN CẤP: Sắp hết thời gian Ân hạn (Grace Period) Dead Man's Switch";
                String timeNoticePlain = graceDaysLeft > 0
                        ? "Thời gian Ân hạn khẩn cấp (Grace Period) trên công tắc an toàn Dead Man's Switch của bạn sắp kết thúc (còn khoảng " + graceDaysLeft + " ngày).\n\n"
                        : "Thời gian Ân hạn khẩn cấp (Grace Period) trên công tắc an toàn Dead Man's Switch của bạn sắp kết thúc.\n\n";
                String plainText = "Kính gửi " + safeRecipient + ",\n\n"
                        + timeNoticePlain
                        + "Nếu bạn vẫn an toàn, vui lòng truy cập ngay trang Dead Man's Switch theo đường dẫn dưới đây và nhấn nút Check-in để hủy kích hoạt quy trình bàn giao di sản:\n"
                        + dmsUrl + "\n\n"
                        + "Sau khi hết thời gian ân hạn, hồ sơ bàn giao sẽ tự động được kích hoạt.\n\n"
                        + "Trân trọng,\n"
                        + "Hệ thống bảo vệ LegacyVault";

                MimeMessage mimeMessage = mailSender.createMimeMessage();
                if (mimeMessage == null) {
                    SimpleMailMessage message = new SimpleMailMessage();
                    message.setFrom(fromEmail);
                    message.setTo(toEmail);
                    message.setSubject(subject);
                    message.setText(plainText);
                    mailSender.send(message);
                    logger.info("Đã gửi email cảnh báo sắp hết hạn Grace Period tới chủ tài khoản: {}", toEmail);
                    return;
                }

                MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
                helper.setFrom(fromEmail != null ? fromEmail : "noreply@legacyvault.com");
                helper.setTo(toEmail);
                helper.setSubject(subject);

                String timeNoticeHtml = graceDaysLeft > 0
                        ? "Thời gian Ân hạn khẩn cấp (<strong>Grace Period</strong>) trên công tắc an toàn <strong>Dead Man's Switch</strong> của bạn sắp kết thúc (còn khoảng <strong>" + graceDaysLeft + " ngày</strong>)."
                        : "Thời gian Ân hạn khẩn cấp (<strong>Grace Period</strong>) trên công tắc an toàn <strong>Dead Man's Switch</strong> của bạn sắp kết thúc.";

                String html = """
                        <div style="font-family: 'Segoe UI', Arial, sans-serif; max-width: 600px; margin: 0 auto; background: #0f172a; color: #f8fafc; border-radius: 12px; overflow: hidden; border: 1px solid #1e293b;">
                          <div style="background: #ef4444; padding: 20px 28px; color: #ffffff;">
                            <h2 style="margin: 0; font-size: 20px;">LegacyVault — Cảnh báo Khẩn cấp (Grace Period)</h2>
                          </div>
                          <div style="padding: 28px;">
                            <p style="font-size: 16px; line-height: 1.6; margin-top: 0;">Kính gửi <strong>%s</strong>,</p>
                            <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                              %s
                            </p>
                            <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                              Nếu bạn vẫn an toàn, vui lòng nhấn ngay vào nút bên dưới để chuyển đến trang <strong>Dead Man's Switch</strong> và thực hiện <strong>Check-in</strong> nhằm hủy quy trình bàn giao di sản:
                            </p>
                            <div style="margin: 28px 0; text-align: center;">
                              <a href="%s" style="display: inline-block; background: #ef4444; color: #ffffff; font-weight: 700; text-decoration: none; padding: 13px 26px; border-radius: 8px; font-size: 15px;">
                                Vào trang Dead Man's Switch để Check-in ngay
                              </a>
                            </div>
                            <p style="font-size: 12px; color: #94a3b8; margin-top: 24px; border-top: 1px solid #1e293b; padding-top: 16px;">
                              Hoặc truy cập trực tiếp đường dẫn sau:<br/>
                              <a href="%s" style="color: #38bdf8;">%s</a>
                            </p>
                          </div>
                        </div>
                        """.formatted(safeRecipient, timeNoticeHtml, dmsUrl, dmsUrl, dmsUrl);

                helper.setText(html, true);
                mailSender.send(mimeMessage);
                logger.info("Đã gửi email cảnh báo sắp hết hạn Grace Period (HTML) tới chủ tài khoản: {}", toEmail);
            } else {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(fromEmail);
                message.setTo(toEmail);
                message.setSubject("[LegacyVault] Thông báo: Chủ tài sản bước vào thời gian Ân hạn Grace Period");
                String executorTimeText = graceDaysLeft > 0
                        ? " và đang trong thời gian Ân hạn (" + graceDaysLeft + " ngày còn lại).\n"
                        : " và thời gian Ân hạn (Grace Period) sắp kết thúc.\n";
                message.setText("Kính gửi Người thi hành " + safeRecipient + ",\n\n"
                        + "Chủ tài sản " + safeOwner
                        + " chưa thực hiện điểm danh theo lịch trình" + executorTimeText
                        + "Hệ thống gửi thông báo này để bạn chuẩn bị và theo dõi tình hình.\n\n"
                        + "Trân trọng,\n"
                        + "Hệ thống bảo vệ LegacyVault");
                mailSender.send(message);
                logger.info("Đã gửi email Grace Period tới Executor: {}", toEmail);
            }
        } catch (Exception e) {
            logger.warn("Không thể gửi email Grace Period tới {}: {}", toEmail, e.getMessage());
        }
    }

    @Async
    @Override
    public void sendHandoverTriggeredNotice(String toEmail, String executorName, String ownerName, String caseNumber) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject(
                    "[LegacyVault] KHẨN CẤP: Kích hoạt quy trình bàn giao di sản (Mã hồ sơ: " + caseNumber + ")");
            message.setText("Kính gửi Người thi hành " + (executorName != null ? executorName : "") + ",\n\n"
                    + "Thời gian Ân hạn của chủ tài sản " + (ownerName != null ? ownerName : "")
                    + " đã kết thúc mà không có tín hiệu phản hồi an toàn.\n\n"
                    + "Hệ thống LegacyVault đã tự động khởi tạo Hồ sơ Bàn giao Di sản Số với Mã hồ sơ: " + caseNumber
                    + ".\n"
                    + "Vui lòng đăng nhập vào cổng Người thi hành để tiến hành tải lên tài liệu xác nhận pháp lý (Giấy chứng tử/xác nhận).\n\n"
                    + "Trân trọng,\n"
                    + "Hệ thống Ủy quyền LegacyVault");

            mailSender.send(message);
            logger.info("Đã gửi thông báo kích hoạt bàn giao tới Executor: {}", toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi thông báo kích hoạt bàn giao tới {}: {}", toEmail, e.getMessage());
        }
    }

    @Override
    public void sendHandoverAccessCodeEmail(String toEmail, String beneficiaryName, String ownerName, String caseNumber,
            String accessCode) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject("[LegacyVault] Thông báo bàn giao di sản số - Mã hồ sơ: " + caseNumber);
            message.setText("Kính gửi " + (beneficiaryName != null ? beneficiaryName : "Người thụ hưởng") + ",\n\n"
                    + "Hồ sơ bàn giao di sản số của " + (ownerName != null ? ownerName : "Chủ tài sản")
                    + " (Mã hồ sơ: " + caseNumber
                    + ") đã được phê duyệt pháp lý và Người thi hành (Executor) đã chính thức kích hoạt bàn giao.\n\n"
                    + "Bạn được chỉ định là người thụ hưởng hợp pháp của các tài sản số này.\n\n"
                    + "THÔNG TIN TIẾP NHẬN DI SẢN:\n"
                    + "  - Mã hồ sơ: " + caseNumber + "\n"
                    + "  - Mã truy cập bảo mật (Access Code): " + accessCode + "\n\n"
                    + "Vui lòng truy cập Cổng Người thụ hưởng (Beneficiary Portal) của LegacyVault để nhập mã truy cập, hoàn tất xác thực danh tính và mở khóa tài sản được ủy thác.\n\n"
                    + "Trân trọng,\n"
                    + "Hệ thống Quản trị & Bàn giao Di sản Số LegacyVault");

            mailSender.send(message);
            logger.info("Đã gửi email Access Code tới Beneficiary: {}", toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email Access Code tới {}: {}. (Mã Access Code phục vụ dev/test: {})",
                    toEmail, e.getMessage(), accessCode);
        }
    }

    @Override
    public void sendVerificationApprovedToExecutor(String executorEmail, String executorName,
            String caseNumber, String beneficiaryEmail,
            String beneficiaryName) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(executorEmail);
            message.setSubject("[LegacyVault] Hồ sơ bàn giao đã được phê duyệt pháp lý - Mã hồ sơ: " + caseNumber);
            message.setText(
                    "Kính gửi Người thi hành " + (executorName != null ? executorName : "") + ",\n\n"
                            + "Hồ sơ bàn giao di sản số với Mã hồ sơ: " + caseNumber
                            + " đã được Bộ phận Xác minh Pháp lý phê duyệt thành công.\n\n"
                            + "Thông tin người thụ hưởng:\n"
                            + "  - Email: " + (beneficiaryEmail != null ? beneficiaryEmail : "Chưa cập nhật") + "\n"
                            + (beneficiaryName != null ? "  - Họ tên: " + beneficiaryName + "\n" : "")
                            + "\nVui lòng đăng nhập vào cổng Người thi hành để tiến hành các bước bàn giao tài sản.\n\n"
                            + "Lưu ý: Email này chỉ được gửi đến Người thi hành. "
                            + "Người thụ hưởng sẽ nhận thông báo riêng ở bước tiếp theo.\n\n"
                            + "Trân trọng,\n"
                            + "Hệ thống Ủy quyền LegacyVault");

            mailSender.send(message);
            logger.info("Đã gửi email thông báo phê duyệt hồ sơ {} tới Executor: {}", caseNumber, executorEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email phê duyệt hồ sơ {} tới Executor {}: {}", caseNumber, executorEmail,
                    e.getMessage());
        }
    }

    @Override
    public void sendVerificationRejectedToExecutor(String executorEmail, String executorName,
            String caseNumber, String reason,
            String reasonCode) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(executorEmail);
            message.setSubject(
                    "[LegacyVault] Thông báo: Hồ sơ bàn giao bị từ chối thẩm định pháp lý - Mã hồ sơ: " + caseNumber);
            message.setText(
                    "Kính gửi Người thi hành " + (executorName != null ? executorName : "") + ",\n\n"
                            + "Hồ sơ bàn giao di sản số với Mã hồ sơ: " + caseNumber
                            + " đã bị Thẩm định viên pháp lý TỪ CHỐI sau khi xem xét tài liệu.\n\n"
                            + "CHI TIẾT TỪ CHỐI:\n"
                            + "  - Mã hồ sơ: " + caseNumber + "\n"
                            + "  - Mã lý do: " + (reasonCode != null ? reasonCode : "INVALID_DOCUMENT") + "\n"
                            + "  - Lý do cụ thể: "
                            + (reason != null ? reason
                                    : "Tài liệu chứng tử không hợp lệ hoặc không đủ điều kiện pháp lý.")
                            + "\n\n"
                            + "HƯỚNG DẪN XỬ LÝ:\n"
                            + "Vui lòng kiểm tra lại tài liệu pháp lý và tải lên lại tài liệu hợp lệ qua Cổng Người thi hành (Executor Console) để Thẩm định viên xem xét lại.\n\n"
                            + "Trân trọng,\n"
                            + "Hệ thống Quản trị & Bàn giao Di sản Số LegacyVault");

            mailSender.send(message);
            logger.info("Đã gửi email thông báo từ chối hồ sơ {} tới Executor: {}", caseNumber, executorEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email từ chối hồ sơ {} tới Executor {}: {}", caseNumber, executorEmail,
                    e.getMessage());
        }
    }

    private String getFrontendBillingUrl() {
        String base = (frontendBaseUrl != null && !frontendBaseUrl.isBlank()) ? frontendBaseUrl.trim() : "http://localhost:5173";
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/dashboard/owner/billing";
    }

    private String formatDurationRemaining(long seconds) {
        long safe = Math.max(1, seconds);
        if (safe < 60) {
            return safe + " giây";
        }
        if (safe < 3600) {
            long mins = safe / 60;
            long secs = safe % 60;
            return secs > 0 ? (mins + " phút " + secs + " giây") : (mins + " phút");
        }
        long days = safe / 86400;
        if (days > 0) {
            return days + " ngày";
        }
        long hours = safe / 3600;
        return hours + " giờ";
    }

    @Async
    @Override
    public void sendSubscriptionRenewalReminderEmail(String toEmail, String ownerName,
                                                     String planDisplayName, long secondsRemaining,
                                                     java.time.LocalDateTime expiresAt) {
        if (toEmail == null || toEmail.isBlank()) {
            return;
        }
        String safeOwner = (ownerName != null && !ownerName.isBlank()) ? ownerName : "Quý khách";
        String safePlan = (planDisplayName != null && !planDisplayName.isBlank()) ? planDisplayName : "Essentials";
        String remainingText = formatDurationRemaining(secondsRemaining);
        String billingUrl = getFrontendBillingUrl();
        String expiresFormatted = expiresAt != null
                ? expiresAt.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy"))
                : "sắp tới";

        String subject = "[LegacyVault] Nhắc nhở: Gói " + safePlan + " sắp hết hạn (" + remainingText + " nữa)";
        String plainText = "Xin chào " + safeOwner + ",\n\n"
                + "Gói dịch vụ " + safePlan + " trên hệ thống LegacyVault của bạn sẽ hết hạn sau khoảng "
                + remainingText + " (lúc " + expiresFormatted + ").\n\n"
                + "Để tiếp tục duy trì hoạt động của tính năng Phân bổ di sản (Assignments) và Công tắc sinh tử (Dead Man's Switch), "
                + "vui lòng truy cập trang Thanh toán để gia hạn ngay (thời gian mua thêm sẽ được cộng dồn trực tiếp vào thời hạn còn lại):\n"
                + billingUrl + "\n\n"
                + "Nếu bạn không gia hạn, khi hết thời gian gói sẽ tự động chuyển về gói Miễn phí (Free) và dữ liệu của bạn vẫn được bảo lưu an toàn.\n\n"
                + "Trân trọng,\n"
                + "Đội ngũ LegacyVault";

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            if (mimeMessage == null) {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(fromEmail);
                message.setTo(toEmail);
                message.setSubject(subject);
                message.setText(plainText);
                mailSender.send(message);
                logger.info("Đã gửi email nhắc gia hạn gói {} tới: {}", safePlan, toEmail);
                return;
            }

            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
            helper.setFrom(fromEmail != null ? fromEmail : "noreply@legacyvault.com");
            helper.setTo(toEmail);
            helper.setSubject(subject);

            String html = """
                    <div style="font-family: 'Segoe UI', Arial, sans-serif; max-width: 600px; margin: 0 auto; background: #0f172a; color: #f8fafc; border-radius: 12px; overflow: hidden; border: 1px solid #1e293b;">
                      <div style="background: #f59e0b; padding: 20px 28px; color: #0f172a;">
                        <h2 style="margin: 0; font-size: 20px;">LegacyVault — Gói %s sắp hết hạn</h2>
                      </div>
                      <div style="padding: 28px;">
                        <p style="font-size: 16px; line-height: 1.6; margin-top: 0;">Xin chào <strong>%s</strong>,</p>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          Gói dịch vụ <strong>%s</strong> của bạn sẽ kết thúc sau khoảng <strong>%s</strong> (vào lúc <strong>%s</strong>).
                        </p>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          Để không bị gián đoạn tính năng <strong>Assignments</strong> và <strong>Dead Man's Switch</strong>, bạn có thể nhấn nút bên dưới để gia hạn hoặc nâng cấp gói. Mọi thời gian mua thêm đều được <strong>cộng dồn trực tiếp</strong> vào thời hạn còn lại của bạn.
                        </p>
                        <div style="margin: 28px 0; text-align: center;">
                          <a href="%s" style="display: inline-block; background: #10b981; color: #0f172a; font-weight: 700; text-decoration: none; padding: 13px 26px; border-radius: 8px; font-size: 15px;">
                            Gia hạn gói ngay trên LegacyVault
                          </a>
                        </div>
                        <p style="font-size: 13px; color: #94a3b8; line-height: 1.55;">
                          Lưu ý: Nếu không gia hạn, khi hết thời gian tài khoản sẽ tự động chuyển về gói <strong>Miễn phí (Free)</strong> (toàn bộ tài sản số và cấu hình bàn giao đã tạo vẫn được bảo lưu an toàn).
                        </p>
                      </div>
                    </div>
                    """.formatted(safePlan, safeOwner, safePlan, remainingText, expiresFormatted, billingUrl);

            helper.setText(html, true);
            mailSender.send(mimeMessage);
            logger.info("Đã gửi email HTML nhắc gia hạn gói {} tới: {}", safePlan, toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email nhắc gia hạn gói tới {}: {}", toEmail, e.getMessage());
        }
    }

    @Async
    @Override
    public void sendSubscriptionExpiredToFreeEmail(String toEmail, String ownerName, String expiredPlanDisplayName) {
        if (toEmail == null || toEmail.isBlank()) {
            return;
        }
        String safeOwner = (ownerName != null && !ownerName.isBlank()) ? ownerName : "Quý khách";
        String safePlan = (expiredPlanDisplayName != null && !expiredPlanDisplayName.isBlank())
                ? expiredPlanDisplayName : "Essentials";
        String billingUrl = getFrontendBillingUrl();

        String subject = "[LegacyVault] Thông báo: Gói " + safePlan + " đã hết hạn — Đã chuyển về gói Miễn phí";
        String plainText = "Xin chào " + safeOwner + ",\n\n"
                + "Gói dịch vụ " + safePlan + " của bạn đã kết thúc thời hạn sử dụng. "
                + "Tài khoản của bạn hiện đã được chuyển về gói Miễn phí (Free).\n\n"
                + "- Tài sản số, danh bạ và tài liệu mã hóa của bạn vẫn hoạt động bình thường.\n"
                + "- Các cấu hình Phân bổ di sản (Assignments) và Dead Man's Switch đã tạo vẫn được bảo lưu an toàn ở chế độ Chỉ xem / Tạm dừng.\n\n"
                + "Bạn có thể đăng ký lại gói Essentials hoặc Yearly Plan bất cứ lúc nào tại:\n"
                + billingUrl + "\n\n"
                + "Trân trọng,\n"
                + "Đội ngũ LegacyVault";

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            if (mimeMessage == null) {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(fromEmail);
                message.setTo(toEmail);
                message.setSubject(subject);
                message.setText(plainText);
                mailSender.send(message);
                logger.info("Đã gửi email thông báo hết hạn gói {} về Free tới: {}", safePlan, toEmail);
                return;
            }

            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
            helper.setFrom(fromEmail != null ? fromEmail : "noreply@legacyvault.com");
            helper.setTo(toEmail);
            helper.setSubject(subject);

            String html = """
                    <div style="font-family: 'Segoe UI', Arial, sans-serif; max-width: 600px; margin: 0 auto; background: #0f172a; color: #f8fafc; border-radius: 12px; overflow: hidden; border: 1px solid #1e293b;">
                      <div style="background: #334155; padding: 20px 28px; color: #f8fafc;">
                        <h2 style="margin: 0; font-size: 20px;">LegacyVault — Đã chuyển về gói Miễn phí (Free)</h2>
                      </div>
                      <div style="padding: 28px;">
                        <p style="font-size: 16px; line-height: 1.6; margin-top: 0;">Xin chào <strong>%s</strong>,</p>
                        <p style="font-size: 15px; line-height: 1.6; color: #cbd5e1;">
                          Thời hạn sử dụng gói <strong>%s</strong> của bạn đã kết thúc. Hệ thống đã tự động chuyển tài khoản của bạn về gói <strong>Miễn phí (Free)</strong>.
                        </p>
                        <ul style="font-size: 14px; line-height: 1.7; color: #cbd5e1; padding-left: 20px;">
                          <li>Tài sản số, người liên hệ và tài liệu đính kèm mã hóa vẫn sử dụng bình thường.</li>
                          <li>Các hồ sơ <strong>Assignments</strong> đã thiết lập được bảo lưu nguyên vẹn ở chế độ <em>Chỉ xem</em>.</li>
                          <li>Bộ đếm <strong>Dead Man's Switch</strong> đã được chuyển sang trạng thái <em>Tạm dừng</em> an toàn.</li>
                        </ul>
                        <div style="margin: 28px 0; text-align: center;">
                          <a href="%s" style="display: inline-block; background: #10b981; color: #0f172a; font-weight: 700; text-decoration: none; padding: 13px 26px; border-radius: 8px; font-size: 15px;">
                            Kích hoạt lại gói trả phí
                          </a>
                        </div>
                      </div>
                    </div>
                    """.formatted(safeOwner, safePlan, billingUrl);

            helper.setText(html, true);
            mailSender.send(mimeMessage);
            logger.info("Đã gửi email HTML thông báo hết hạn gói {} về Free tới: {}", safePlan, toEmail);
        } catch (Exception e) {
            logger.warn("Không thể gửi email thông báo hết hạn gói tới {}: {}", toEmail, e.getMessage());
        }
    }
}
