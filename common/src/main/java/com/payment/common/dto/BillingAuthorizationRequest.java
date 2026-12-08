package com.payment.common.dto;
public record BillingAuthorizationRequest(
    @jakarta.validation.constraints.NotBlank String authKey,
    @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(min=22,max=255) String customerKey) {}
