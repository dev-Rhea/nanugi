package com.payment.paymentservice.batch;

import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentBatchItem.BatchItemStatus;
import com.payment.paymentservice.dto.request.BatchPaymentRequest;
import com.payment.paymentservice.dto.response.BatchPaymentResponse;
import com.payment.paymentservice.repository.PaymentBatchItemRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.stereotype.Service;

/**
 * Spring Batch 일괄 결제 잡을 실행합니다.
 * - 참가자를 DB에 PENDING 상태로 저장 후 배치 잡 실행
 * - Step 메타데이터로 재시작 시 완료된 건은 자동 스킵
 * - 멱등성 키로 중복 결제 방지
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchPaymentJobLauncher {

    private final JobLauncher jobLauncher;
    private final Job batchPaymentJob;
    private final PaymentBatchItemRepository batchItemRepository;

    public BatchPaymentResponse launch(BatchPaymentRequest request) {
        Long groupBuyId = request.groupBuyId();

        // 1. 참가자를 DB에 저장 (이미 존재하면 스킵 - 재시작 지원)
        for (BatchPaymentRequest.ParticipantPaymentInfo p : request.participants()) {
            if (!batchItemRepository.existsByGroupBuyIdAndParticipantId(groupBuyId, p.participantId())) {
                batchItemRepository.save(PaymentBatchItem.builder()
                    .groupBuyId(groupBuyId)
                    .participantId(p.participantId())
                    .nickname(p.nickname())
                    .billingKey(p.billingKey())
                    .amount(request.pricePerPerson())
                    .build());
            }
        }

        // 2. Spring Batch 잡 실행 (동기)
        JobParameters params = new JobParametersBuilder()
            .addLong("groupBuyId", groupBuyId)
            .addString("productName", request.productName())
            .addLong("runTime", System.currentTimeMillis())
            .toJobParameters();

        try {
            JobExecution execution = jobLauncher.run(batchPaymentJob, params);
            log.info("Batch payment job completed: status={}, groupBuyId={}, executionId={}",
                execution.getStatus(), groupBuyId, execution.getId());
        } catch (Exception e) {
            log.error("Batch payment job failed to launch: groupBuyId={}", groupBuyId, e);
            throw new CustomException(CustomErrorCode.INTERNAL_SERVER_ERROR, "일괄 결제 처리 중 오류가 발생했습니다.");
        }

        // 3. 결과 수집 및 응답 생성
        List<PaymentBatchItem> results = batchItemRepository.findByGroupBuyId(groupBuyId);

        int successCount = (int) results.stream().filter(r -> r.getStatus() == BatchItemStatus.SUCCESS).count();
        int failCount = (int) results.stream().filter(r -> r.getStatus() == BatchItemStatus.FAILED).count();

        List<BatchPaymentResponse.ParticipantPaymentResult> participantResults = results.stream()
            .map(r -> new BatchPaymentResponse.ParticipantPaymentResult(
                r.getParticipantId(),
                r.getNickname(),
                r.getStatus() == BatchItemStatus.SUCCESS,
                r.getPaymentKey(),
                null,
                r.getErrorMessage()
            ))
            .toList();

        log.info("Batch payment completed: groupBuyId={}, success={}, fail={}", groupBuyId, successCount, failCount);
        return new BatchPaymentResponse(groupBuyId, successCount, failCount, participantResults, failCount == 0);
    }
}
