package com.legacyvault.service;

import com.legacyvault.config.SepayProperties;
import com.legacyvault.entity.BillingCycle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SepayPaymentCodeServiceTest {

    private SepayProperties properties;
    private SepayPaymentCodeService codeService;

    @BeforeEach
    void setUp() {
        properties = new SepayProperties();
        properties.setPaymentCodePrefix("LV");
        properties.setBankName("VietinBank");
        properties.setAccountNumber("101234567890");
        properties.setAccountName("LEGACY VAULT");
        properties.setQrBaseUrl("https://qr.sepay.vn/img");
        properties.setEssentialsMonthlyVnd(new BigDecimal("99000"));
        properties.setPlusYearlyVnd(new BigDecimal("1990000"));
        codeService = new SepayPaymentCodeService(properties);
    }

    @Test
    void extractsPaymentCodeWithMixedCaseSpacesAndBankFormatting() {
        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("LV8K9P2M4X", null));

        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("chuyen khoan lv8k9p2m4x goi plus", null));

        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("MBVCB.83920123.LV8K9P2M4X.CT tu 101234567890 NGUYEN VAN A", null));

        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("Thanh toan LV 8K9P2M4X ngay", null));

        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("Thanh toan LV-8K9P2M4X", null));

        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("SEVQR LV8K9P2M4X", null));

        assertEquals(Optional.of("LV8K9P2M4X"),
                codeService.extractPaymentCode("CT nhanh SEVQRLV8K9P2M4X FT26328", null));
    }

    @Test
    void returnsEmptyWhenNoValidPaymentCodeIsPresent() {
        assertEquals(Optional.empty(),
                codeService.extractPaymentCode("NGUYEN VAN A chuyen tien mua goi", null));
        assertEquals(Optional.empty(),
                codeService.extractPaymentCode("LV123", null)); // shorter than 6 suffix chars
        assertEquals(Optional.empty(),
                codeService.extractPaymentCode(null, null));
    }

    @Test
    void generatesNonSequentialAlphanumericPaymentCodeWithPrefix() {
        String code1 = codeService.generateUniqueCode(null);
        String code2 = codeService.generateUniqueCode(null);

        assertTrue(code1.matches("^LV[2-9A-HJ-NP-Z]{8}$"), "Unexpected format: " + code1);
        assertTrue(code2.matches("^LV[2-9A-HJ-NP-Z]{8}$"), "Unexpected format: " + code2);
        assertNotEquals(code1, code2);
    }

    @Test
    void buildsVietinBankSepayQrUrlWithServerAmountAndPaymentCode() {
        String qrUrl = codeService.buildQrCodeUrl(new BigDecimal("199000.00"), "LV8K9P2M4X");

        assertTrue(qrUrl.startsWith("https://qr.sepay.vn/img?"));
        assertTrue(qrUrl.contains("acc=101234567890"));
        assertTrue(qrUrl.contains("bank=VietinBank"));
        assertTrue(qrUrl.contains("amount=199000"));
        assertTrue(qrUrl.contains("SEVQR") && qrUrl.contains("LV8K9P2M4X"));
    }

    @Test
    void resolvesServerSideVndPriceForPaidPlansAndRejectsFreePlan() {
        assertEquals(new BigDecimal("99000"), codeService.resolveAmountVnd("essentials", BillingCycle.MONTHLY));
        assertEquals(new BigDecimal("1990000"), codeService.resolveAmountVnd("plus", BillingCycle.YEARLY));
        assertThrows(BillingException.class, () -> codeService.resolveAmountVnd("free", BillingCycle.MONTHLY));
    }
}
