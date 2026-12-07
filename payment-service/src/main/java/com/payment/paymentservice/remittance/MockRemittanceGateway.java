package com.payment.paymentservice.remittance;

import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 송금 Mock 구현체 (개발/테스트용)
 * senderKakaoUuid가 "FAIL_"로 시작하면 실패 처리 (테스트 시나리오용)
 */
@Slf4j
@Component
@Profile("!production")
public class MockRemittanceGateway implements RemittanceGateway {

    @Override
    public RemittanceResult remit(RemittanceCommand command) {
        log.info("Mock 송금 처리: sender={}, receiver={}/{}, amount={}, memo={}",
            command.senderKakaoUuid(), command.receiverBank(), command.receiverAccount(),
            command.amount(), command.memo());

        if (command.senderKakaoUuid() != null && command.senderKakaoUuid().startsWith("FAIL_")) {
            log.info("Mock 송금 실패 처리 (테스트): sender={}", command.senderKakaoUuid());
            return RemittanceResult.failure("MOCK_FAIL", "Mock 송금 실패 (테스트용)");
        }

        String transactionId = "TXN_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        log.info("Mock 송금 성공: transactionId={}", transactionId);
        return RemittanceResult.success(transactionId);
    }
}