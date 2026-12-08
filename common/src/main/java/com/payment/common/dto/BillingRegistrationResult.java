package com.payment.common.dto;
public record BillingRegistrationResult(String billingKey, String customerKey, String cardCompany, String cardNumberMasked) {}
