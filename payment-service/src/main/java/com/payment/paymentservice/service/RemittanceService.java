package com.payment.paymentservice.service;

import com.payment.common.domain.PaymentStatus;
import com.payment.common.domain.SettlementParticipant;
import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.dto.request.RemittanceRequest;
import com.payment.paymentservice.dto.response.RemittanceResponse;
import com.payment.paymentservice.lock.DistributedLock;
import com.payment.paymentservice.remittance.RemittanceGateway;
import com.payment.paymentservice.remittance.RemittanceGateway.RemittanceCommand;
import com.payment.paymentservice.remittance.RemittanceGateway.RemittanceResult;
import com.payment.paymentservice.repository.SettlementParticipantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class RemittanceService {

    private final RemittanceGateway remittanceGateway;
    private final SettlementParticipantRepository participantRepository;

    /**
     * 정산 참여자의 송금을 처리합니다.
     * 분산 락 + 상태 체크로 중복 송금을 방지합니다.
     */
    @Transactional
    @DistributedLock(key = "'lock:remittance:' + #request.participantId()", waitTime = 3, leaseTime = 30)
    public RemittanceResponse processRemittance(Long memberId, RemittanceRequest request) {
        SettlementParticipant participant = participantRepository.findById(request.participantId())
            .orElseThrow(() -> new CustomException(CustomErrorCode.NOT_FOUND));

        verifyParticipantOwner(participant, memberId);

        if (participant.getPaymentStatus() == PaymentStatus.CONFIRMED) {
            log.info("이미 완료된 송금: participantId={}", request.participantId());
            return RemittanceResponse.alreadyCompleted(request.participantId());
        }

        RemittanceResult result = remittanceGateway.remit(new RemittanceCommand(
            participant.getKakaoUuid(),
            participant.getSettlement().getReceiverAccountNumber(),
            participant.getSettlement().getReceiverBank() != null
                ? participant.getSettlement().getReceiverBank().name() : null,
            participant.getTotalAmount(),
            participant.getSettlement().getTitle()
        ));

        if (result.success()) {
            participant.confirmPayment();
            log.info("송금 성공: participantId={}, transactionId={}", request.participantId(), result.transactionId());
            return RemittanceResponse.success(request.participantId(), result.transactionId());
        } else {
            log.warn("송금 실패: participantId={}, error={}", request.participantId(), result.errorMessage());
            return RemittanceResponse.failure(request.participantId(), result.errorCode(), result.errorMessage());
        }
    }

    private void verifyParticipantOwner(SettlementParticipant participant, Long memberId) {
        if (participant.getMember() != null && !participant.getMember().getId().equals(memberId)) {
            throw new CustomException(CustomErrorCode.FORBIDDEN);
        }
    }
}
