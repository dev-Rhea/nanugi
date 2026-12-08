package com.payment.paymentservice.controller;
import com.payment.common.dto.*;
import com.payment.common.exception.*;
import com.payment.paymentservice.payment.PaymentGateway;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/internal/billing-keys")
public class InternalBillingController {
    private final PaymentGateway gateway;
    private final String serviceKey;
    public InternalBillingController(PaymentGateway gateway, @Value("${internal.service-key:}") String serviceKey) {
        this.gateway=gateway; this.serviceKey=serviceKey;
    }
    @PostMapping("/issue")
    public BillingRegistrationResult issue(@RequestHeader(value="X-Internal-Service-Key",required=false) String key,
                                           @Valid @RequestBody BillingAuthorizationRequest request) {
        if (serviceKey.isBlank() || key == null || !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8)))
            throw new CustomException(CustomErrorCode.FORBIDDEN);
        return gateway.issueBillingKey(request.authKey(),request.customerKey());
    }
}
