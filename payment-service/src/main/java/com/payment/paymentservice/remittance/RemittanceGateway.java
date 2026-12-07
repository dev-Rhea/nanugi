package com.payment.paymentservice.remittance;

import java.math.BigDecimal;

/**
 * 송금 처리 인터페이스
 *
 * <p>실서비스 전환 시 구현체만 교체하면 됩니다:
 * <ul>
 *   <li>개발/테스트: {@link MockRemittanceGateway} (@Profile("!production"))</li>
 *   <li>실서비스: {@link KakaoPayRemittanceGateway} (@Profile("production"), 파트너 계약 필요)</li>
 * </ul>
 */
public interface RemittanceGateway {

    RemittanceResult remit(RemittanceCommand command);

    record RemittanceCommand(
        String senderKakaoUuid,
        String receiverAccount,
        String receiverBank,
        BigDecimal amount,
        String memo
    ) {}

    record RemittanceResult(
        boolean success,
        String transactionId,
        String errorCode,
        String errorMessage
    ) {
        public static RemittanceResult success(String transactionId) {
            return new RemittanceResult(true, transactionId, null, null);
        }

        public static RemittanceResult failure(String errorCode, String errorMessage) {
            return new RemittanceResult(false, null, errorCode, errorMessage);
        }
    }
}
