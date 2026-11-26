package com.legacyvault.controller;

import com.legacyvault.dto.SepayWebhookResponse;
import com.legacyvault.service.SepayPaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SepayWebhookController {

    private final SepayPaymentService sepayPaymentService;

    public SepayWebhookController(SepayPaymentService sepayPaymentService) {
        this.sepayPaymentService = sepayPaymentService;
    }

    @PostMapping({"/api/v1/payments/sepay-webhook", "/api/payments/sepay-webhook"})
    public ResponseEntity<SepayWebhookResponse> receiveWebhook(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody(required = false) String rawPayload
    ) {
        SepayWebhookResponse response = sepayPaymentService.processWebhook(authorizationHeader, rawPayload);
        return ResponseEntity.ok(response);
    }
}
