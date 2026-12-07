package com.payment.paymentservice.batch;

import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.payment.PaymentGateway;
import com.payment.paymentservice.payment.PaymentGateway.PaymentResult;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.stereotype.Component;

/**
 * 참가자별 개별 결제를 처리합니다.
 * Redisson 분산 락으로 동시 중복 결제를 방지합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ParticipantPaymentProcessor implements ItemProcessor<PaymentBatchItem, PaymentBatchItem> {

    private final PaymentGateway paymentGateway;
    private final RedissonClient redissonClient;

    @Override
    public PaymentBatchItem process(PaymentBatchItem item) throws Exception {
        String lockKey = "lock:payment:" + item.getGroupBuyId() + ":" + item.getParticipantId();
        RLock lock = redissonClient.getLock(lockKey);

        boolean acquired = lock.tryLock(3, 30, TimeUnit.SECONDS);
        if (!acquired) {
            log.warn("Lock acquisition failed: groupBuyId={}, participantId={}",
                item.getGroupBuyId(), item.getParticipantId());
            throw new CustomException(CustomErrorCode.LOCK_ACQUISITION_FAILED);
        }

        try {
            String orderId = generateOrderId(item.getGroupBuyId(), item.getParticipantId());
            log.info("Processing payment: groupBuyId={}, participantId={}, orderId={}",
                item.getGroupBuyId(), item.getParticipantId(), orderId);

            PaymentResult result = paymentGateway.processPayment(
                item.getBillingKey(), orderId, item.getAmount(), item.getNickname()
            );

            if (result.success()) {
                item.markSuccess(orderId, result.paymentKey());
                log.info("Payment success: orderId={}, paymentKey={}", orderId, result.paymentKey());
            } else {
                item.markFailed(orderId, result.errorMessage());
                log.warn("Payment failed: orderId={}, error={}", orderId, result.errorMessage());
            }
            return item;
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private String generateOrderId(Long groupBuyId, Long participantId) {
        return String.format("GB%d_P%d_%s", groupBuyId, participantId,
            UUID.randomUUID().toString().substring(0, 8));
    }
}
