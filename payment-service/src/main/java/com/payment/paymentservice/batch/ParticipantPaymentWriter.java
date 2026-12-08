package com.payment.paymentservice.batch;

import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentBatchItem.PaymentBatchItemStatus;
import com.payment.paymentservice.event.PaymentEventPublisher;
import com.payment.paymentservice.repository.PaymentBatchItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;

/**
 * 청크(100건) 단위 결제 결과를 DB에 저장하고 PaymentOutbox에 이벤트를 기록합니다.
 * 청크 단위 트랜잭션으로 부분 성공/실패를 관리합니다.
 */
@Slf4j
@RequiredArgsConstructor
public class ParticipantPaymentWriter implements ItemWriter<PaymentBatchItem> {

    private final PaymentBatchItemRepository batchItemRepository;
    private final PaymentEventPublisher eventPublisher;
    private final com.payment.paymentservice.repository.GroupBuyParticipantRepository participants;
    private final com.payment.paymentservice.event.BatchCompletionPublisher completion;

    @Override
    public void write(Chunk<? extends PaymentBatchItem> chunk) {
        log.info("Writing chunk of {} payment items", chunk.getItems().size());

        for (PaymentBatchItem item : chunk.getItems()) {
            var participant = participants.findByIdAndGroupBuy_Id(item.getParticipantId(), item.getGroupBuyId())
                .orElseThrow(() -> new com.payment.common.exception.CustomException(com.payment.common.exception.CustomErrorCode.INVALID_REQUEST));
            var status = participant.getPaymentStatus();
            // 늦게 도착한 실패나 과거 성공이 결제 완료/환불 상태를 되돌리지 않는다.
            if (status != com.payment.common.domain.GroupBuyParticipant.ParticipantPaymentStatus.PAID
                && status != com.payment.common.domain.GroupBuyParticipant.ParticipantPaymentStatus.REFUNDED) {
                if (item.isSuccessful()) participant.markPaymentSuccess(item.getAmount(), item.getPaymentKey(), item.getReceiptUrl());
                else participant.markPaymentFailed();
            }
            batchItemRepository.save(item);

            if (item.isSuccessful()) {
                eventPublisher.publishPaymentSuccess(item);
            } else {
                eventPublisher.publishPaymentFailed(item);
            }
        }
        batchItemRepository.flush();
        chunk.getItems().stream().map(PaymentBatchItem::getGroupBuyId).distinct().forEach(completion::enqueueIfComplete);
    }
}
