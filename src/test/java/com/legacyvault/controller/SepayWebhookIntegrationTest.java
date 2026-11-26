package com.legacyvault.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.legacyvault.entity.BillingCycle;
import com.legacyvault.entity.PaymentOrder;
import com.legacyvault.entity.PaymentOrderStatus;
import com.legacyvault.entity.PaymentTransaction;
import com.legacyvault.entity.SubscriptionStatus;
import com.legacyvault.entity.TransactionMatchStatus;
import com.legacyvault.entity.User;
import com.legacyvault.entity.UserSubscription;
import com.legacyvault.repository.PaymentOrderRepository;
import com.legacyvault.repository.PaymentTransactionRepository;
import com.legacyvault.repository.UserRepository;
import com.legacyvault.repository.UserSubscriptionRepository;
import com.legacyvault.service.SepayPaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:sepay_integration_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "sepay.webhook-api-key=test-sepay-secret-key-2026",
        "sepay.bank-name=VietinBank",
        "sepay.account-number=101234567890",
        "sepay.account-name=LEGACY VAULT",
        "sepay.prices.essentials-monthly-vnd=99000",
        "sepay.prices.plus-yearly-vnd=1990000"
})
@AutoConfigureMockMvc
class SepayWebhookIntegrationTest {

    private static final String VALID_AUTH_HEADER = "Apikey test-sepay-secret-key-2026";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PaymentOrderRepository orderRepository;
    @Autowired private PaymentTransactionRepository transactionRepository;
    @Autowired private UserSubscriptionRepository subscriptionRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private SepayPaymentService sepayPaymentService;

    @BeforeEach
    void cleanUp() {
        transactionRepository.deleteAll();
        orderRepository.deleteAll();
        subscriptionRepository.deleteAll();
    }

    private UsernamePasswordAuthenticationToken ownerAuth(String userId) {
        return new UsernamePasswordAuthenticationToken(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_VAULT_OWNER")));
    }

    private UsernamePasswordAuthenticationToken adminAuth(String adminId) {
        return new UsernamePasswordAuthenticationToken(
                adminId, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    @Test
    void fullHappyPath_createOrder_receiveSepayWebhook_activatesSubscription_andPollingReturnsPaid() throws Exception {
        // 1. Vault Owner creates a SePay payment order for "plus" YEARLY
        MvcResult createResult = mockMvc.perform(post("/api/v1/billing/orders")
                        .with(authentication(ownerAuth("owner-101")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":\"plus\",\"billingCycle\":\"YEARLY\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.bankName").value("VietinBank"))
                .andExpect(jsonPath("$.amount").value(1990000))
                .andExpect(jsonPath("$.currency").value("VND"))
                .andReturn();

        JsonNode createdOrder = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String orderId = createdOrder.get("orderId").asText();
        String paymentCode = createdOrder.get("paymentCode").asText();
        assertTrue(paymentCode.startsWith("LV"));

        // 2. SePay sends a valid incoming webhook with the payment code embedded in bank content
        String webhookPayload = """
                {
                  "id": 500001,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:30:00",
                  "accountNumber": "101234567890",
                  "code": null,
                  "content": "CT nhanh 247 den: MBVCB.12345.SEVQR %s.NGUYEN VAN A chuyen tien",
                  "transferType": "in",
                  "transferAmount": 1990000,
                  "accumulated": 5199000,
                  "referenceCode": "FT2632800001"
                }
                """.formatted(paymentCode.toLowerCase());

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.orderId").value(orderId));

        // 3. Verify database state: Order is PAID, Transaction is MATCHED, Subscription is ACTIVE
        PaymentOrder updatedOrder = orderRepository.findById(orderId).orElseThrow();
        assertEquals(PaymentOrderStatus.PAID, updatedOrder.getStatus());
        assertNotNull(updatedOrder.getPaidAt());

        PaymentTransaction tx = transactionRepository.findBySepayId(500001L).orElseThrow();
        assertEquals(TransactionMatchStatus.MATCHED, tx.getMatchStatus());
        assertEquals(orderId, tx.getOrderId());

        UserSubscription sub = subscriptionRepository.findByUserId("owner-101").orElseThrow();
        assertEquals("plus", sub.getPlanId());
        assertEquals(BillingCycle.YEARLY, sub.getBillingCycle());
        assertEquals(SubscriptionStatus.ACTIVE, sub.getStatus());

        // 4. React polling endpoint returns PAID
        mockMvc.perform(get("/api/v1/billing/orders/{orderId}/payment-status", orderId)
                        .with(authentication(ownerAuth("owner-101"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.subscription.planId").value("plus"))
                .andExpect(jsonPath("$.subscription.status").value("ACTIVE"));
    }

    @Test
    void duplicateSepayId_isIdempotentAndProcessedOnlyOnce() throws Exception {
        PaymentOrder order = orderRepository.save(new PaymentOrder(
                UUID.randomUUID().toString(), "owner-102", "essentials", BillingCycle.MONTHLY,
                new BigDecimal("99000"), "VND", "LVDUPL1234", PaymentOrderStatus.PENDING,
                LocalDateTime.now().plusMinutes(15)));

        String payload = """
                {
                  "id": 500002,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:35:00",
                  "accountNumber": "101234567890",
                  "content": "LVDUPL1234",
                  "transferType": "in",
                  "transferAmount": 99000,
                  "referenceCode": "FT2632800002"
                }
                """;

        // First call succeeds and marks order PAID
        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        LocalDateTime firstPaidAt = orderRepository.findById(order.getOrderId()).orElseThrow().getPaidAt();

        // Second call with the same sepay_id returns 200 DUPLICATE_IGNORED without creating another record
        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("DUPLICATE_IGNORED"));

        assertEquals(1, transactionRepository.count());
        assertEquals(firstPaidAt, orderRepository.findById(order.getOrderId()).orElseThrow().getPaidAt());
    }

    @Test
    void concurrentWebhooksWithSameSepayId_onlyProcessedOnce() throws Exception {
        PaymentOrder order = orderRepository.save(new PaymentOrder(
                UUID.randomUUID().toString(), "owner-concurrent", "plus", BillingCycle.MONTHLY,
                new BigDecimal("199000"), "VND", "LVCONC8888", PaymentOrderStatus.PENDING,
                LocalDateTime.now().plusMinutes(15)));

        String payload = """
                {
                  "id": 500099,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:36:00",
                  "accountNumber": "101234567890",
                  "content": "LVCONC8888",
                  "transferType": "in",
                  "transferAmount": 199000,
                  "referenceCode": "FT2632800099"
                }
                """;

        int threadCount = 4;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            tasks.add(() -> {
                readyLatch.countDown();
                startLatch.await();
                return mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                                .header("Authorization", VALID_AUTH_HEADER)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> task : tasks) {
            futures.add(executor.submit(task));
        }
        readyLatch.await();
        startLatch.countDown();

        for (Future<Integer> future : futures) {
            assertEquals(200, future.get());
        }
        executor.shutdown();

        assertEquals(1, transactionRepository.count());
        assertEquals(PaymentOrderStatus.PAID, orderRepository.findById(order.getOrderId()).orElseThrow().getStatus());
    }

    @Test
    void amountMismatch_marksOrderNeedsReview_andDoesNotActivateSubscription() throws Exception {
        PaymentOrder order = orderRepository.save(new PaymentOrder(
                UUID.randomUUID().toString(), "owner-underpaid", "essentials", BillingCycle.MONTHLY,
                new BigDecimal("99000"), "VND", "LVMISM5555", PaymentOrderStatus.PENDING,
                LocalDateTime.now().plusMinutes(15)));

        String underpaidPayload = """
                {
                  "id": 500003,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:40:00",
                  "accountNumber": "101234567890",
                  "content": "Chuyen khoan LVMISM5555",
                  "transferType": "in",
                  "transferAmount": 50000,
                  "referenceCode": "FT2632800003"
                }
                """;

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(underpaidPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("NEEDS_REVIEW"));

        PaymentOrder updatedOrder = orderRepository.findById(order.getOrderId()).orElseThrow();
        assertEquals(PaymentOrderStatus.NEEDS_REVIEW, updatedOrder.getStatus());
        assertEquals("AMOUNT_MISMATCH", updatedOrder.getReviewReason());
        assertTrue(subscriptionRepository.findByUserId("owner-underpaid").isEmpty());

        PaymentTransaction tx = transactionRepository.findBySepayId(500003L).orElseThrow();
        assertEquals(TransactionMatchStatus.AMOUNT_MISMATCH, tx.getMatchStatus());
    }

    @Test
    void contentWithoutPaymentCode_recordsUnmatchedTransaction() throws Exception {
        String unmatchedPayload = """
                {
                  "id": 500004,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:41:00",
                  "accountNumber": "101234567890",
                  "content": "NGUYEN VAN B chuyen tien mua goi",
                  "transferType": "in",
                  "transferAmount": 199000,
                  "referenceCode": "FT2632800004"
                }
                """;

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unmatchedPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("UNMATCHED"));

        PaymentTransaction tx = transactionRepository.findBySepayId(500004L).orElseThrow();
        assertEquals(TransactionMatchStatus.UNMATCHED, tx.getMatchStatus());
        assertNull(tx.getOrderId());
        assertNotNull(tx.getRawPayload());
    }

    @Test
    void expiredOrderReceivingLatePayment_movesToNeedsReview_andAdminCanManuallyAssign() throws Exception {
        // 1. Create an overdue PENDING order and run the expiry job
        PaymentOrder order = orderRepository.save(new PaymentOrder(
                UUID.randomUUID().toString(), "owner-late", "plus", BillingCycle.YEARLY,
                new BigDecimal("1990000"), "VND", "LVLATE7777", PaymentOrderStatus.PENDING,
                LocalDateTime.now().minusMinutes(2)));

        int expiredCount = sepayPaymentService.expireOverdueOrders();
        assertEquals(1, expiredCount);
        assertEquals(PaymentOrderStatus.EXPIRED, orderRepository.findById(order.getOrderId()).orElseThrow().getStatus());

        // 2. Late webhook arrives after expiration
        String latePayload = """
                {
                  "id": 500005,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:45:00",
                  "accountNumber": "101234567890",
                  "content": "LVLATE7777",
                  "transferType": "in",
                  "transferAmount": 1990000,
                  "referenceCode": "FT2632800005"
                }
                """;

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(latePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NEEDS_REVIEW"));

        PaymentOrder reviewOrder = orderRepository.findById(order.getOrderId()).orElseThrow();
        assertEquals(PaymentOrderStatus.NEEDS_REVIEW, reviewOrder.getStatus());
        assertEquals("LATE_PAYMENT", reviewOrder.getReviewReason());
        assertTrue(subscriptionRepository.findByUserId("owner-late").isEmpty());

        PaymentTransaction tx = transactionRepository.findBySepayId(500005L).orElseThrow();
        assertEquals(TransactionMatchStatus.LATE_PAYMENT, tx.getMatchStatus());

        // 3. Admin queries unmatched/review endpoint and manually assigns the transaction
        mockMvc.perform(get("/api/v1/admin/payments/unmatched")
                        .with(authentication(adminAuth("admin-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransactions").value(1))
                .andExpect(jsonPath("$.totalReviewOrders").value(1));

        mockMvc.perform(post("/api/v1/admin/payments/{txId}/assign", tx.getTransactionId())
                        .with(authentication(adminAuth("admin-1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + order.getOrderId() + "\",\"note\":\"Approved late transfer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.subscription.planId").value("plus"))
                .andExpect(jsonPath("$.subscription.status").value("ACTIVE"));

        assertEquals(PaymentOrderStatus.PAID, orderRepository.findById(order.getOrderId()).orElseThrow().getStatus());
        assertEquals(TransactionMatchStatus.MANUAL_ASSIGNED,
                transactionRepository.findById(tx.getTransactionId()).orElseThrow().getMatchStatus());
    }

    @Test
    void outgoingTransaction_isIgnoredWithoutSaving() throws Exception {
        String outgoingPayload = """
                {
                  "id": 500006,
                  "gateway": "VietinBank",
                  "transactionDate": "2026-11-24 10:46:00",
                  "accountNumber": "101234567890",
                  "content": "Rut tien",
                  "transferType": "out",
                  "transferAmount": 500000
                }
                """;

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(outgoingPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED_OUTGOING"));

        assertEquals(0, transactionRepository.count());
    }

    @Test
    void invalidOrMissingApiKey_returns401AndWritesNothing() throws Exception {
        String payload = """
                {
                  "id": 500007,
                  "gateway": "VietinBank",
                  "transferType": "in",
                  "transferAmount": 199000,
                  "content": "LV8K9P2M4X"
                }
                """;

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", "Apikey wrong-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        assertEquals(0, transactionRepository.count());
    }

    @Test
    void adminPaymentOverview_calculatesVndRevenueByPlan_andResolvesUserFullName() throws Exception {
        User owner = new User();
        owner.setFullName("Lê Lâm Sinh");
        owner.setEmail("sinh.owner.overview@example.com");
        owner.setPasswordHash("hashed-pw");
        owner = userRepository.save(owner);

        PaymentOrder essentialsOrder = orderRepository.save(new PaymentOrder(
                UUID.randomUUID().toString(), owner.getId(), "essentials", BillingCycle.MONTHLY,
                new BigDecimal("99000"), "VND", "LVOVER1111", PaymentOrderStatus.PENDING,
                LocalDateTime.now().plusMinutes(15)));

        PaymentOrder plusOrder = orderRepository.save(new PaymentOrder(
                UUID.randomUUID().toString(), owner.getId(), "plus", BillingCycle.YEARLY,
                new BigDecimal("1990000"), "VND", "LVOVER2222", PaymentOrderStatus.PENDING,
                LocalDateTime.now().plusMinutes(15)));

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "id": 600001,
                                  "gateway": "VietinBank",
                                  "transactionDate": "2026-11-27 03:20:00",
                                  "accountNumber": "101234567890",
                                  "content": "SEVQR LVOVER1111",
                                  "transferType": "in",
                                  "transferAmount": 99000,
                                  "referenceCode": "FT26331001"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        mockMvc.perform(post("/api/v1/payments/sepay-webhook")
                        .header("Authorization", VALID_AUTH_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "id": 600002,
                                  "gateway": "VietinBank",
                                  "transactionDate": "2026-11-27 03:21:00",
                                  "accountNumber": "101234567890",
                                  "content": "SEVQR LVOVER2222",
                                  "transferType": "in",
                                  "transferAmount": 1990000,
                                  "referenceCode": "FT26331002"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        // Legacy mock USD transaction should NOT pollute VND revenue KPIs
        transactionRepository.save(new PaymentTransaction(
                UUID.randomUUID().toString(), owner.getId(), "essentials", BillingCycle.YEARLY,
                new BigDecimal("49.00"), "USD", com.legacyvault.entity.PaymentStatus.SUCCEEDED,
                "mock_ref", null, null, "VISA", "4242"));

        mockMvc.perform(get("/api/v1/admin/payments/overview")
                        .with(authentication(adminAuth("admin-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSucceededCount").value(2))
                .andExpect(jsonPath("$.totalRevenueVnd").value(2089000.0))
                .andExpect(jsonPath("$.essentialsRevenueVnd").value(99000.0))
                .andExpect(jsonPath("$.yearlyPlanRevenueVnd").value(1990000.0))
                .andExpect(jsonPath("$.succeededTransactions[0].userFullName").value("Lê Lâm Sinh"))
                .andExpect(jsonPath("$.succeededTransactions[0].userEmail").value("sinh.owner.overview@example.com"));
    }
}
