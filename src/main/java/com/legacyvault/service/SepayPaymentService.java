package com.legacyvault.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.legacyvault.config.SepayProperties;
import com.legacyvault.dto.AdminAssignPaymentRequest;
import com.legacyvault.dto.AdminPaymentOverviewResponse;
import com.legacyvault.dto.AdminPaymentTransactionDto;
import com.legacyvault.dto.AdminUnmatchedPaymentsResponse;
import com.legacyvault.dto.CreatePaymentOrderRequest;
import com.legacyvault.dto.PaymentOrderResponse;
import com.legacyvault.dto.SepayWebhookPayload;
import com.legacyvault.dto.SepayWebhookResponse;
import com.legacyvault.dto.SubscriptionResponse;
import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.PaymentOrder;
import com.legacyvault.entity.PaymentOrderStatus;
import com.legacyvault.entity.PaymentStatus;
import com.legacyvault.entity.PaymentTransaction;
import com.legacyvault.entity.SubscriptionStatus;
import com.legacyvault.entity.TransactionMatchStatus;
import com.legacyvault.entity.User;
import com.legacyvault.entity.UserSubscription;
import com.legacyvault.repository.PaymentOrderRepository;
import com.legacyvault.repository.PaymentTransactionRepository;
import com.legacyvault.repository.UserRepository;
import com.legacyvault.repository.UserSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class SepayPaymentService {

    private static final Logger logger = LoggerFactory.getLogger(SepayPaymentService.class);
    private static final DateTimeFormatter SEPAY_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaymentOrderRepository orderRepository;
    private final PaymentTransactionRepository transactionRepository;
    private final UserSubscriptionRepository subscriptionRepository;
    private final PlanCatalogService planCatalog;
    private final SepayProperties sepayProperties;
    private final SepayPaymentCodeService paymentCodeService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditLogService auditLogService;
    private final TransactionTemplate transactionTemplate;
    private final SubscriptionLifecycleService subscriptionLifecycleService;
    private final UserRepository userRepository;

    public SepayPaymentService(
            PaymentOrderRepository orderRepository,
            PaymentTransactionRepository transactionRepository,
            UserSubscriptionRepository subscriptionRepository,
            PlanCatalogService planCatalog,
            SepayProperties sepayProperties,
            SepayPaymentCodeService paymentCodeService,
            ObjectMapper objectMapper,
            ApplicationEventPublisher eventPublisher,
            AuditLogService auditLogService,
            PlatformTransactionManager transactionManager
    ) {
        this(orderRepository, transactionRepository, subscriptionRepository, planCatalog,
                sepayProperties, paymentCodeService, objectMapper, eventPublisher,
                auditLogService, transactionManager, null, null);
    }

    public SepayPaymentService(
            PaymentOrderRepository orderRepository,
            PaymentTransactionRepository transactionRepository,
            UserSubscriptionRepository subscriptionRepository,
            PlanCatalogService planCatalog,
            SepayProperties sepayProperties,
            SepayPaymentCodeService paymentCodeService,
            ObjectMapper objectMapper,
            ApplicationEventPublisher eventPublisher,
            AuditLogService auditLogService,
            PlatformTransactionManager transactionManager,
            SubscriptionLifecycleService subscriptionLifecycleService
    ) {
        this(orderRepository, transactionRepository, subscriptionRepository, planCatalog,
                sepayProperties, paymentCodeService, objectMapper, eventPublisher,
                auditLogService, transactionManager, subscriptionLifecycleService, null);
    }

    @Autowired
    public SepayPaymentService(
            PaymentOrderRepository orderRepository,
            PaymentTransactionRepository transactionRepository,
            UserSubscriptionRepository subscriptionRepository,
            PlanCatalogService planCatalog,
            SepayProperties sepayProperties,
            SepayPaymentCodeService paymentCodeService,
            ObjectMapper objectMapper,
            ApplicationEventPublisher eventPublisher,
            AuditLogService auditLogService,
            PlatformTransactionManager transactionManager,
            SubscriptionLifecycleService subscriptionLifecycleService,
            UserRepository userRepository
    ) {
        this.orderRepository = orderRepository;
        this.transactionRepository = transactionRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.planCatalog = planCatalog;
        this.sepayProperties = sepayProperties;
        this.paymentCodeService = paymentCodeService;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.auditLogService = auditLogService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.subscriptionLifecycleService = subscriptionLifecycleService;
        this.userRepository = userRepository;
    }

    @Transactional
    public PaymentOrderResponse createOrder(String userId, CreatePaymentOrderRequest request) {
        planCatalog.requirePlan(request.planId());
        if ("free".equalsIgnoreCase(request.planId())) {
            throw BillingException.badRequest("FREE_PLAN_NO_ORDER", "The free plan does not require a bank transfer order.");
        }

        BillingCycle effectiveCycle = "plus".equalsIgnoreCase(request.planId())
                ? BillingCycle.YEARLY
                : BillingCycle.MONTHLY;
        BigDecimal amountVnd = paymentCodeService.resolveAmountVnd(request.planId(), effectiveCycle);
        String paymentCode = paymentCodeService.generateUniqueCode(orderRepository);
        LocalDateTime now = LocalDateTime.now();
        int expiryMinutes = Math.max(1, sepayProperties.getOrderExpiryMinutes());
        LocalDateTime expiresAt = now.plusMinutes(expiryMinutes);

        PaymentOrder order = new PaymentOrder(
                UUID.randomUUID().toString(),
                userId,
                request.planId().toLowerCase(),
                effectiveCycle,
                amountVnd,
                "VND",
                paymentCode,
                PaymentOrderStatus.PENDING,
                expiresAt
        );
        order = orderRepository.save(order);
        return toOrderResponse(order, currentSubscriptionResponse(userId));
    }

    @Transactional
    public PaymentOrderResponse getOrderStatus(String userId, String orderId) {
        PaymentOrder order = orderRepository.findByOrderIdAndUserId(orderId, userId)
                .orElseThrow(BillingException::notFound);

        LocalDateTime now = LocalDateTime.now();
        if (order.getStatus() == PaymentOrderStatus.PENDING && !order.getExpiresAt().isAfter(now)) {
            order.markExpired();
            order = orderRepository.save(order);
        }
        return toOrderResponse(order, currentSubscriptionResponse(userId));
    }

    @Transactional
    public PaymentOrderResponse cancelOrder(String userId, String orderId) {
        PaymentOrder order = orderRepository.findByOrderIdAndUserId(orderId, userId)
                .orElseThrow(BillingException::notFound);

        if (order.getStatus() == PaymentOrderStatus.PAID) {
            throw BillingException.conflict("Cannot cancel an order that has already been paid.");
        }
        if (order.getStatus() == PaymentOrderStatus.PENDING) {
            order.markCancelled();
            order = orderRepository.save(order);
        }
        return toOrderResponse(order, currentSubscriptionResponse(userId));
    }

    @Transactional
    public int expireOverdueOrders() {
        LocalDateTime now = LocalDateTime.now();
        List<PaymentOrder> overdueOrders = orderRepository.findByStatusAndExpiresAtLessThanEqual(
                PaymentOrderStatus.PENDING, now);
        for (PaymentOrder order : overdueOrders) {
            order.markExpired();
        }
        if (!overdueOrders.isEmpty()) {
            orderRepository.saveAll(overdueOrders);
            logger.info("Expired {} overdue SePay payment orders.", overdueOrders.size());
        }
        return overdueOrders.size();
    }

    public void verifyWebhookApiKey(String authHeader) {
        String expectedKey = sepayProperties.getWebhookApiKey();
        if (expectedKey == null || expectedKey.isBlank()) {
            throw new BillingException(HttpStatus.UNAUTHORIZED, "WEBHOOK_AUTH_NOT_CONFIGURED",
                    "SePay webhook API key is not configured.");
        }
        if (authHeader == null || authHeader.isBlank()) {
            throw new BillingException(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_KEY",
                    "Missing Authorization header.");
        }
        String trimmed = authHeader.trim();
        String prefix = "Apikey ";
        if (trimmed.length() <= prefix.length()
                || !trimmed.regionMatches(true, 0, prefix, 0, prefix.length())) {
            throw new BillingException(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_KEY",
                    "Invalid Authorization scheme. Expected 'Apikey <key>'.");
        }
        String providedKey = trimmed.substring(prefix.length()).trim();
        boolean matches = MessageDigest.isEqual(
                expectedKey.getBytes(StandardCharsets.UTF_8),
                providedKey.getBytes(StandardCharsets.UTF_8)
        );
        if (!matches) {
            throw new BillingException(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_KEY",
                    "Invalid SePay webhook API key.");
        }
    }

    public SepayWebhookResponse processWebhook(String authHeader, String rawPayload) {
        verifyWebhookApiKey(authHeader);

        if (rawPayload == null || rawPayload.isBlank()) {
            throw BillingException.badRequest("INVALID_WEBHOOK_PAYLOAD", "Webhook body cannot be empty.");
        }

        final SepayWebhookPayload payload;
        try {
            payload = objectMapper.readValue(rawPayload, SepayWebhookPayload.class);
        } catch (JsonProcessingException ex) {
            throw BillingException.badRequest("INVALID_WEBHOOK_PAYLOAD", "Malformed JSON payload.");
        }

        if (payload == null || payload.id() == null || payload.transferAmount() == null) {
            throw BillingException.badRequest("INVALID_WEBHOOK_PAYLOAD",
                    "Webhook payload is missing required fields (id, transferAmount).");
        }

        if (!"in".equalsIgnoreCase(payload.transferType())) {
            return new SepayWebhookResponse(true, "IGNORED_OUTGOING",
                    "Ignored non-incoming transaction.", null, null);
        }

        if (payload.transferAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return new SepayWebhookResponse(true, "IGNORED_NON_POSITIVE",
                    "Ignored non-positive transfer amount.", null, null);
        }

        try {
            return transactionTemplate.execute(status -> handleIncomingWebhookInTransaction(payload, rawPayload));
        } catch (DataIntegrityViolationException duplicateEx) {
            logger.info("Concurrent duplicate SePay webhook sepay_id={} safely ignored.", payload.id());
            return new SepayWebhookResponse(true, "DUPLICATE_IGNORED",
                    "Duplicate sepay_id ignored.", null, null);
        }
    }

    protected SepayWebhookResponse handleIncomingWebhookInTransaction(SepayWebhookPayload payload, String rawPayload) {
        if (transactionRepository.existsBySepayId(payload.id())) {
            return new SepayWebhookResponse(true, "DUPLICATE_IGNORED",
                    "Duplicate sepay_id ignored.", null, null);
        }

        LocalDateTime txDate = parseTransactionDate(payload.transactionDate());
        Optional<String> extractedCodeOpt = paymentCodeService.extractPaymentCode(payload.content(), payload.code());

        if (extractedCodeOpt.isEmpty()) {
            saveWebhookTransaction(payload, rawPayload, txDate, null, null,
                    PaymentStatus.PENDING_REVIEW, TransactionMatchStatus.UNMATCHED,
                    "NO_PAYMENT_CODE", "No payment code found in transfer content.");
            return new SepayWebhookResponse(true, "UNMATCHED",
                    "Recorded unmatched transaction (no payment code).", null, null);
        }

        String extractedCode = extractedCodeOpt.get();
        Optional<PaymentOrder> lockedOrderOpt = orderRepository.findByPaymentCodeForUpdate(extractedCode);

        if (lockedOrderOpt.isEmpty()) {
            saveWebhookTransaction(payload, rawPayload, txDate, null, extractedCode,
                    PaymentStatus.PENDING_REVIEW, TransactionMatchStatus.UNMATCHED,
                    "ORDER_NOT_FOUND", "No order matched payment code " + extractedCode);
            return new SepayWebhookResponse(true, "UNMATCHED",
                    "Recorded unmatched transaction (order not found).", null, extractedCode);
        }

        PaymentOrder order = lockedOrderOpt.get();

        // Case 1: Order already PAID earlier (customer transferred twice for the same code)
        if (order.getStatus() == PaymentOrderStatus.PAID) {
            saveWebhookTransaction(payload, rawPayload, txDate, order, extractedCode,
                    PaymentStatus.PENDING_REVIEW, TransactionMatchStatus.DUPLICATE,
                    "ORDER_ALREADY_PAID", "Order was already paid by an earlier transaction.");
            return new SepayWebhookResponse(true, "ALREADY_PAID",
                    "Order is already paid; recorded duplicate transfer.", order.getOrderId(), extractedCode);
        }

        LocalDateTime now = LocalDateTime.now();
        boolean isExpiredByTime = order.getStatus() == PaymentOrderStatus.PENDING
                && !order.getExpiresAt().isAfter(now);

        // Case 2: Order is EXPIRED or CANCELLED (or expired right before webhook arrived)
        if (order.getStatus() == PaymentOrderStatus.EXPIRED
                || order.getStatus() == PaymentOrderStatus.CANCELLED
                || isExpiredByTime) {
            order.markNeedsReview("LATE_PAYMENT");
            orderRepository.save(order);
            saveWebhookTransaction(payload, rawPayload, txDate, order, extractedCode,
                    PaymentStatus.PENDING_REVIEW, TransactionMatchStatus.LATE_PAYMENT,
                    "LATE_PAYMENT", "Transfer received after order expired or was cancelled.");
            return new SepayWebhookResponse(true, "NEEDS_REVIEW",
                    "Late payment recorded for admin review.", order.getOrderId(), extractedCode);
        }

        // Case 3: Amount mismatch (underpaid or overpaid)
        if (payload.transferAmount().compareTo(order.getAmount()) != 0) {
            order.markNeedsReview("AMOUNT_MISMATCH");
            orderRepository.save(order);
            saveWebhookTransaction(payload, rawPayload, txDate, order, extractedCode,
                    PaymentStatus.PENDING_REVIEW, TransactionMatchStatus.AMOUNT_MISMATCH,
                    "AMOUNT_MISMATCH",
                    "Expected " + order.getAmount().toPlainString() + " VND but received "
                            + payload.transferAmount().toPlainString() + " VND.");
            return new SepayWebhookResponse(true, "NEEDS_REVIEW",
                    "Amount mismatch recorded for admin review.", order.getOrderId(), extractedCode);
        }

        // Case 4: Exact match on PENDING (or NEEDS_REVIEW) order
        order.markPaid(now);
        orderRepository.save(order);

        PaymentTransaction savedTx = saveWebhookTransaction(payload, rawPayload, txDate, order, extractedCode,
                PaymentStatus.SUCCEEDED, TransactionMatchStatus.MATCHED, null, null);

        activateSubscriptionForOrder(order, now);

        eventPublisher.publishEvent(new OrderPaidEvent(
                order.getOrderId(),
                order.getUserId(),
                order.getPlanId(),
                order.getBillingCycle(),
                order.getAmount(),
                order.getCurrency(),
                order.getPaymentCode(),
                savedTx.getTransactionId()
        ));

        return new SepayWebhookResponse(true, "PAID",
                "Order matched and subscription activated.", order.getOrderId(), extractedCode);
    }

    @Transactional(readOnly = true)
    public AdminPaymentOverviewResponse getPaymentOverview() {
        List<PaymentTransaction> succeededVnd = transactionRepository
                .findByStatusAndCurrencyIgnoreCaseOrderByCreatedAtDesc(PaymentStatus.SUCCEEDED, "VND");

        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal essentialsRevenue = BigDecimal.ZERO;
        BigDecimal yearlyPlanRevenue = BigDecimal.ZERO;
        Set<String> userIds = new HashSet<>();

        for (PaymentTransaction tx : succeededVnd) {
            BigDecimal amt = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
            totalRevenue = totalRevenue.add(amt);
            if ("plus".equalsIgnoreCase(tx.getPlanId())) {
                yearlyPlanRevenue = yearlyPlanRevenue.add(amt);
            } else if ("essentials".equalsIgnoreCase(tx.getPlanId())) {
                essentialsRevenue = essentialsRevenue.add(amt);
            }
            if (tx.getUserId() != null && !tx.getUserId().isBlank()) {
                userIds.add(tx.getUserId());
            }
        }

        Map<String, User> usersById = loadUsersByIds(userIds);
        List<AdminPaymentTransactionDto> txDtos = succeededVnd.stream()
                .map(tx -> toAdminTransactionDto(tx, usersById.get(tx.getUserId())))
                .toList();

        long unmatchedCount = transactionRepository.countByMatchStatusIn(List.of(
                TransactionMatchStatus.UNMATCHED,
                TransactionMatchStatus.AMOUNT_MISMATCH,
                TransactionMatchStatus.LATE_PAYMENT,
                TransactionMatchStatus.DUPLICATE
        ));

        return new AdminPaymentOverviewResponse(
                totalRevenue,
                essentialsRevenue,
                yearlyPlanRevenue,
                succeededVnd.size(),
                unmatchedCount,
                txDtos
        );
    }

    @Transactional(readOnly = true)
    public AdminUnmatchedPaymentsResponse listUnmatchedAndReview(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw BillingException.badRequest("INVALID_PAGE", "Page must be non-negative and size between 1 and 100.");
        }
        PageRequest pageable = PageRequest.of(page, size);
        Page<PaymentTransaction> unmatchedTxPage = transactionRepository.findByMatchStatusInOrderByCreatedAtDesc(
                List.of(
                        TransactionMatchStatus.UNMATCHED,
                        TransactionMatchStatus.AMOUNT_MISMATCH,
                        TransactionMatchStatus.LATE_PAYMENT,
                        TransactionMatchStatus.DUPLICATE
                ),
                pageable
        );
        Page<PaymentOrder> reviewOrdersPage = orderRepository.findByStatusInOrderByCreatedAtDesc(
                List.of(
                        PaymentOrderStatus.NEEDS_REVIEW,
                        PaymentOrderStatus.PENDING,
                        PaymentOrderStatus.EXPIRED
                ),
                pageable
        );

        Set<String> userIds = new HashSet<>();
        unmatchedTxPage.getContent().stream()
                .map(PaymentTransaction::getUserId)
                .filter(Objects::nonNull)
                .forEach(userIds::add);
        reviewOrdersPage.getContent().stream()
                .map(PaymentOrder::getUserId)
                .filter(Objects::nonNull)
                .forEach(userIds::add);
        Map<String, User> usersById = loadUsersByIds(userIds);

        List<AdminPaymentTransactionDto> txDtos = unmatchedTxPage.getContent().stream()
                .map(tx -> toAdminTransactionDto(tx, usersById.get(tx.getUserId())))
                .toList();
        List<PaymentOrderResponse> orderDtos = reviewOrdersPage.getContent().stream()
                .map(order -> toOrderResponse(order, null, usersById.get(order.getUserId())))
                .toList();

        return new AdminUnmatchedPaymentsResponse(
                txDtos,
                orderDtos,
                page,
                size,
                unmatchedTxPage.getTotalElements(),
                reviewOrdersPage.getTotalElements()
        );
    }

    @Transactional
    public PaymentOrderResponse assignTransactionToOrder(
            String adminId,
            String ipAddress,
            String transactionId,
            AdminAssignPaymentRequest request
    ) {
        PaymentTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(BillingException::notFound);

        PaymentOrder order = orderRepository.findByIdForUpdate(request.orderId().trim())
                .orElseThrow(BillingException::notFound);

        if (order.getStatus() == PaymentOrderStatus.PAID) {
            throw BillingException.conflict("This order has already been marked as PAID.");
        }

        LocalDateTime now = LocalDateTime.now();
        String note = (request.note() == null || request.note().isBlank())
                ? "Manually assigned by admin " + adminId
                : request.note().trim();

        order.markPaid(now);
        orderRepository.save(order);

        transaction.assignToOrder(order, note);
        transactionRepository.save(transaction);

        UserSubscription subscription = activateSubscriptionForOrder(order, now);

        try {
            auditLogService.recordLog(
                    adminId,
                    "Admin",
                    "ADMIN",
                    "SEPAY_MANUAL_ASSIGN",
                    "Order:" + order.getPaymentCode(),
                    "SUCCESS",
                    ipAddress != null ? ipAddress : "127.0.0.1",
                    "Assigned transaction " + transactionId + " (sepayId=" + transaction.getSepayId()
                            + ", amount=" + transaction.getAmount() + ") to order " + order.getOrderId()
                            + ". Note: " + note
            );
        } catch (Exception ex) {
            logger.warn("Could not record audit log for manual payment assignment", ex);
        }

        eventPublisher.publishEvent(new OrderPaidEvent(
                order.getOrderId(),
                order.getUserId(),
                order.getPlanId(),
                order.getBillingCycle(),
                order.getAmount(),
                order.getCurrency(),
                order.getPaymentCode(),
                transaction.getTransactionId()
        ));

        return toOrderResponse(order, toSubscriptionResponse(subscription));
    }

    private PaymentTransaction saveWebhookTransaction(
            SepayWebhookPayload payload,
            String rawPayload,
            LocalDateTime txDate,
            PaymentOrder order,
            String extractedCode,
            PaymentStatus paymentStatus,
            TransactionMatchStatus matchStatus,
            String failureCode,
            String failureMessage
    ) {
        PaymentTransaction tx = PaymentTransaction.fromSepayWebhook(
                UUID.randomUUID().toString(),
                payload.id(),
                order != null ? order.getOrderId() : null,
                order != null ? order.getUserId() : null,
                order != null ? order.getPlanId() : null,
                order != null ? order.getBillingCycle() : null,
                payload.transferAmount(),
                "VND",
                paymentStatus,
                matchStatus,
                extractedCode,
                payload.gateway(),
                payload.accountNumber(),
                payload.content(),
                payload.referenceCode(),
                txDate,
                rawPayload,
                failureCode,
                failureMessage
        );
        return transactionRepository.saveAndFlush(tx);
    }

    private UserSubscription activateSubscriptionForOrder(PaymentOrder order, LocalDateTime now) {
        if (subscriptionLifecycleService != null) {
            return subscriptionLifecycleService.activateOrStackPaidSubscription(
                    order.getUserId(), order.getPlanId(), now);
        }
        LocalDateTime periodEnd = order.getBillingCycle() == BillingCycle.YEARLY
                ? now.plusYears(1)
                : now.plusMonths(1);
        UserSubscription subscription = subscriptionRepository.findByUserId(order.getUserId())
                .orElseGet(() -> new UserSubscription(
                        UUID.randomUUID().toString(),
                        order.getUserId(),
                        order.getPlanId(),
                        order.getBillingCycle(),
                        SubscriptionStatus.ACTIVE,
                        now,
                        periodEnd,
                        false
                ));
        subscription.activate(order.getPlanId(), order.getBillingCycle(), now, periodEnd, false);
        return subscriptionRepository.save(subscription);
    }

    private SubscriptionResponse currentSubscriptionResponse(String userId) {
        UserSubscription sub = subscriptionRepository.findByUserId(userId)
                .orElseGet(() -> new UserSubscription("", userId, "free", BillingCycle.MONTHLY,
                        SubscriptionStatus.ACTIVE, null, null, false));
        if (subscriptionLifecycleService != null && !sub.getSubscriptionId().isEmpty()) {
            sub = subscriptionLifecycleService.evaluateSubscription(sub, LocalDateTime.now());
        }
        return toSubscriptionResponse(sub);
    }

    private SubscriptionResponse toSubscriptionResponse(UserSubscription subscription) {
        return new SubscriptionResponse(
                subscription.getPlanId(),
                subscription.getBillingCycle(),
                subscription.getStatus(),
                subscription.getStartedAt(),
                subscription.getCurrentPeriodEndsAt(),
                subscription.getGracePeriodEndsAt(),
                subscription.isAutoRenew()
        );
    }

    private Map<String, User> loadUsersByIds(Set<String> userIds) {
        Map<String, User> map = new HashMap<>();
        if (userRepository == null || userIds == null || userIds.isEmpty()) {
            return map;
        }
        try {
            for (User u : userRepository.findAllById(userIds)) {
                if (u != null && u.getId() != null) {
                    map.put(u.getId(), u);
                }
            }
        } catch (Exception ex) {
            logger.warn("Could not batch-load user profiles for admin payments view: {}", ex.getMessage());
        }
        return map;
    }

    private PaymentOrderResponse toOrderResponse(PaymentOrder order, SubscriptionResponse subscription) {
        User owner = (userRepository != null && order.getUserId() != null)
                ? userRepository.findById(order.getUserId()).orElse(null)
                : null;
        return toOrderResponse(order, subscription, owner);
    }

    private PaymentOrderResponse toOrderResponse(PaymentOrder order, SubscriptionResponse subscription, User owner) {
        String transferContent = paymentCodeService.buildTransferContent(order.getPaymentCode());
        String qrUrl = paymentCodeService.buildQrCodeUrl(order.getAmount(), order.getPaymentCode());
        return new PaymentOrderResponse(
                order.getOrderId(),
                order.getUserId(),
                owner != null ? owner.getFullName() : null,
                owner != null ? owner.getEmail() : null,
                order.getPlanId(),
                order.getBillingCycle(),
                order.getAmount(),
                order.getCurrency(),
                order.getPaymentCode(),
                transferContent,
                order.getStatus(),
                order.getReviewReason(),
                sepayProperties.getBankName(),
                sepayProperties.getAccountNumber(),
                sepayProperties.getAccountName(),
                qrUrl,
                order.getExpiresAt(),
                order.getPaidAt(),
                order.getCreatedAt(),
                LocalDateTime.now(),
                subscription
        );
    }

    private AdminPaymentTransactionDto toAdminTransactionDto(PaymentTransaction tx, User owner) {
        return new AdminPaymentTransactionDto(
                tx.getTransactionId(),
                tx.getSepayId(),
                tx.getOrderId(),
                tx.getUserId(),
                owner != null ? owner.getFullName() : null,
                owner != null ? owner.getEmail() : null,
                tx.getPlanId(),
                tx.getBillingCycle(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getStatus(),
                tx.getMatchStatus(),
                tx.getExtractedPaymentCode(),
                tx.getBankGateway(),
                tx.getAccountNumber(),
                tx.getTransferContent(),
                tx.getProviderTransactionReference(),
                tx.getTransactionDate(),
                tx.getRawPayload(),
                tx.getFailureCode(),
                tx.getFailureMessage(),
                tx.getCreatedAt()
        );
    }

    private LocalDateTime parseTransactionDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.parse(rawDate.trim(), SEPAY_DATE_FORMAT);
        } catch (DateTimeParseException ex) {
            return LocalDateTime.now();
        }
    }
}
