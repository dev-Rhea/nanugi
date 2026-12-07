package com.payment.paymentservice.batch;

import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentBatchItem.BatchItemStatus;
import com.payment.paymentservice.event.PaymentEventPublisher;
import com.payment.paymentservice.repository.PaymentBatchItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.stereotype.Component;

/**
 * 청크(100건) 단위 결제 결과를 DB에 저장하고 PaymentOutbox에 이벤트를 기록합니다.
 * 청크 단위 트랜잭션으로 부분 성공/실패를 관리합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ParticipantPaymentWriter implements ItemWriter<PaymentBatchItem> {

    private final PaymentBatchItemRepository batchItemRepository;
    private final PaymentEventPublisher eventPublisher;

    @Override
    public void write(Chunk<? extends PaymentBatchItem> chunk) {
        log.info("Writing chunk of {} payment items", chunk.getItems().size());

        for (PaymentBatchItem item : chunk.getItems()) {
            batchItemRepository.save(item);

            if (item.getStatus() == BatchItemStatus.SUCCESS) {
                eventPublisher.publishPaymentSuccess(item);
            } else {
                eventPublisher.publishPaymentFailed(item);
            }
        }
    }
}
