package com.payment.paymentservice.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record ProcessPaymentRequest(
    @NotBlank String billingKey,
    @NotBlank String orderId,
    @com.payment.common.validation.WonAmount BigDecimal amount,
    @NotBlank String orderName,
    Long participantId,
    String participantNickname,
    String customerKey
) {
    public ProcessPaymentRequest(String billingKey, String orderId, BigDecimal amount, String orderName, Long participantId, String participantNickname) {
        this(billingKey,orderId,amount,orderName,participantId,participantNickname,null);
    }
}
