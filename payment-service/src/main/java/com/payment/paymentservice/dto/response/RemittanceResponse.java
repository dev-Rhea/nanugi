package com.payment.paymentservice.dto.response;

public record RemittanceResponse(
    boolean success,
    Long participantId,
    String transactionId,
    String status,
    String errorCode,
    String errorMessage
) {
    public static RemittanceResponse success(Long participantId, String transactionId) {
        return new RemittanceResponse(true, participantId, transactionId, "COMPLETED", null, null);
    }

    public static RemittanceResponse alreadyCompleted(Long participantId) {
        return new RemittanceResponse(true, participantId, null, "ALREADY_COMPLETED", null, null);
    }

    public static RemittanceResponse failure(Long participantId, String errorCode, String errorMessage) {
        return new RemittanceResponse(false, participantId, null, "FAILED", errorCode, errorMessage);
    }
}