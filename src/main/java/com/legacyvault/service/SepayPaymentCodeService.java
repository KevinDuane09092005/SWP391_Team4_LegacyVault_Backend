package com.legacyvault.service;

import com.legacyvault.config.SepayProperties;
import com.legacyvault.entity.BillingCycle;
import com.legacyvault.repository.PaymentOrderRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SepayPaymentCodeService {

    private static final String CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int RANDOM_SUFFIX_LENGTH = 8;
    private static final int MAX_GENERATION_ATTEMPTS = 10;

    private final SepayProperties sepayProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public SepayPaymentCodeService(SepayProperties sepayProperties) {
        this.sepayProperties = sepayProperties;
    }

    public String generateUniqueCode(PaymentOrderRepository orderRepository) {
        String prefix = normalizedPrefix();
        for (int attempt = 0; attempt < MAX_GENERATION_ATTEMPTS; attempt++) {
            StringBuilder builder = new StringBuilder(prefix.length() + RANDOM_SUFFIX_LENGTH);
            builder.append(prefix);
            for (int i = 0; i < RANDOM_SUFFIX_LENGTH; i++) {
                int index = secureRandom.nextInt(CODE_ALPHABET.length());
                builder.append(CODE_ALPHABET.charAt(index));
            }
            String candidate = builder.toString();
            if (orderRepository == null || !orderRepository.existsByPaymentCode(candidate)) {
                return candidate;
            }
        }
        throw BillingException.conflict("Could not generate a unique payment code. Please try again.");
    }

    public Optional<String> extractPaymentCode(String content, String fallbackCode) {
        Optional<String> fromContent = extractFromText(content);
        if (fromContent.isPresent()) {
            return fromContent;
        }
        return extractFromText(fallbackCode);
    }

    public Optional<String> extractFromText(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String prefix = Pattern.quote(normalizedPrefix());
        // Matches prefix even if preceded by SEVQR without space (e.g. "SEVQRLV8K9P2M4X" or "SEVQR LV8K9P2M4X")
        Pattern pattern = Pattern.compile("(?i)(?:^|[^A-Z0-9]|SEVQR)(" + prefix + ")[\\s\\-_]*([A-Z0-9]{6,10})(?=$|[^A-Z0-9])");
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            String matchedPrefix = matcher.group(1).toUpperCase(Locale.ROOT);
            String matchedSuffix = matcher.group(2).toUpperCase(Locale.ROOT);
            return Optional.of(matchedPrefix + matchedSuffix);
        }
        return Optional.empty();
    }

    /**
     * Builds the exact bank transfer description required by SePay for the configured bank.
     * Note: Personal VietinBank accounts connected via SePay API require the "SEVQR " keyword
     * at the start of the transfer content so VietinBank pushes real-time notifications to SePay.
     */
    public String buildTransferContent(String paymentCode) {
        String bank = sepayProperties.getBankName();
        if (bank != null) {
            String normalizedBank = bank.trim().toLowerCase(Locale.ROOT);
            if (normalizedBank.contains("vietin") || "icb".equals(normalizedBank)) {
                return "SEVQR " + paymentCode;
            }
        }
        return paymentCode;
    }

    public String buildQrCodeUrl(BigDecimal amount, String paymentCode) {
        long wholeVndAmount = amount != null ? amount.longValue() : 0L;
        String description = buildTransferContent(paymentCode);
        return UriComponentsBuilder.fromHttpUrl(sepayProperties.getQrBaseUrl())
                .queryParam("acc", sepayProperties.getAccountNumber())
                .queryParam("bank", sepayProperties.getBankName())
                .queryParam("amount", wholeVndAmount)
                .queryParam("des", description)
                .queryParam("template", "compact")
                .build()
                .encode()
                .toUriString();
    }

    public BigDecimal resolveAmountVnd(String planId, BillingCycle billingCycle) {
        if ("essentials".equalsIgnoreCase(planId)) {
            return sepayProperties.getEssentialsMonthlyVnd();
        }
        if ("plus".equalsIgnoreCase(planId)) {
            return sepayProperties.getPlusYearlyVnd();
        }
        throw BillingException.badRequest("INVALID_PAID_PLAN", "SePay orders are only available for paid plans.");
    }

    private String normalizedPrefix() {
        String raw = sepayProperties.getPaymentCodePrefix();
        return (raw == null || raw.isBlank()) ? "LV" : raw.trim().toUpperCase(Locale.ROOT);
    }
}
