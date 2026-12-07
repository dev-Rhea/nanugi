package com.payment.paymentservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.payment.common.domain.Bank;
import com.payment.common.domain.Member;
import com.payment.common.domain.PaymentStatus;
import com.payment.common.domain.Settlement;
import com.payment.common.domain.SettlementParticipant;
import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.dto.request.RemittanceRequest;
import com.payment.paymentservice.dto.response.RemittanceResponse;
import com.payment.paymentservice.remittance.RemittanceGateway;
import com.payment.paymentservice.remittance.RemittanceGateway.RemittanceResult;
import com.payment.paymentservice.repository.SettlementParticipantRepository;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * RemittanceService 단위 테스트.
 *
 * 검증 포인트:
 *  1. 정상 송금 → participant.confirmPayment() 호출, transactionId 반환
 *  2. 이미 완료된 참여자 → ALREADY_COMPLETED (멱등성)
 *  3. 존재하지 않는 참여자 → NOT_FOUND 예외
 *  4. 다른 회원이 요청 → FORBIDDEN 예외
 *  5. 게이트웨이 실패 → FAILED 응답
 */
class RemittanceServiceTest {

    private RemittanceGateway remittanceGateway;
    private SettlementParticipantRepository participantRepository;
    private RemittanceService remittanceService;

    @BeforeEach
    void setUp() {
        remittanceGateway = mock(RemittanceGateway.class);
        participantRepository = mock(SettlementParticipantRepository.class);
        remittanceService = new RemittanceService(remittanceGateway, participantRepository);
    }

    @Test
    @DisplayName("정상 송금: 참여자 확인 후 게이트웨이 호출, 상태 CONFIRMED로 변경")
    void processRemittance_success() {
        // given
        Long memberId = 1L;
        Long participantId = 10L;
        SettlementParticipant participant = pendingParticipant(participantId, memberId);

        when(participantRepository.findById(participantId)).thenReturn(Optional.of(participant));
        when(remittanceGateway.remit(any())).thenReturn(RemittanceResult.success("TXN_ABCDEF123456"));

        // when
        RemittanceResponse response = remittanceService.processRemittance(memberId, new RemittanceRequest(participantId));

        // then
        assertThat(response.success()).isTrue();
        assertThat(response.transactionId()).isEqualTo("TXN_ABCDEF123456");
        assertThat(response.status()).isEqualTo("COMPLETED");
        verify(participant).confirmPayment();
    }

    @Test
    @DisplayName("이미 입금 확인된 참여자 → ALREADY_COMPLETED 반환, 게이트웨이 미호출")
    void processRemittance_alreadyCompleted_idempotent() {
        // given
        Long memberId = 1L;
        Long participantId = 10L;
        SettlementParticipant participant = completedParticipant(participantId, memberId);

        when(participantRepository.findById(participantId)).thenReturn(Optional.of(participant));

        // when
        RemittanceResponse response = remittanceService.processRemittance(memberId, new RemittanceRequest(participantId));

        // then
        assertThat(response.success()).isTrue();
        assertThat(response.status()).isEqualTo("ALREADY_COMPLETED");
        verify(remittanceGateway, never()).remit(any());
    }

    @Test
    @DisplayName("존재하지 않는 참여자 ID → NOT_FOUND 예외")
    void processRemittance_participantNotFound() {
        // given
        when(participantRepository.findById(999L)).thenReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() ->
            remittanceService.processRemittance(1L, new RemittanceRequest(999L))
        )
            .isInstanceOf(CustomException.class)
            .extracting("customErrorCode")
            .isEqualTo(CustomErrorCode.NOT_FOUND);

        verify(remittanceGateway, never()).remit(any());
    }

    @Test
    @DisplayName("다른 회원이 타인의 정산 참여자에 송금 요청 → FORBIDDEN 예외")
    void processRemittance_differentMember_forbidden() {
        // given
        Long ownerMemberId = 1L;
        Long attackerMemberId = 99L;
        Long participantId = 10L;
        SettlementParticipant participant = pendingParticipant(participantId, ownerMemberId);

        when(participantRepository.findById(participantId)).thenReturn(Optional.of(participant));

        // when & then
        assertThatThrownBy(() ->
            remittanceService.processRemittance(attackerMemberId, new RemittanceRequest(participantId))
        )
            .isInstanceOf(CustomException.class)
            .extracting("customErrorCode")
            .isEqualTo(CustomErrorCode.FORBIDDEN);

        verify(remittanceGateway, never()).remit(any());
    }

    @Test
    @DisplayName("게이트웨이 송금 실패 → FAILED 응답 반환, confirmPayment 미호출")
    void processRemittance_gatewayFails_returnsFailed() {
        // given
        Long memberId = 1L;
        Long participantId = 10L;
        SettlementParticipant participant = pendingParticipant(participantId, memberId);

        when(participantRepository.findById(participantId)).thenReturn(Optional.of(participant));
        when(remittanceGateway.remit(any()))
            .thenReturn(RemittanceResult.failure("INSUFFICIENT_BALANCE", "잔액이 부족합니다"));

        // when
        RemittanceResponse response = remittanceService.processRemittance(memberId, new RemittanceRequest(participantId));

        // then
        assertThat(response.success()).isFalse();
        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.errorCode()).isEqualTo("INSUFFICIENT_BALANCE");
        verify(participant, never()).confirmPayment();
    }

    @Test
    @DisplayName("member가 null인 참여자(카카오 UUID 전용)는 권한 체크를 통과한다")
    void processRemittance_nullMember_noForbidden() {
        // given
        Long memberId = 1L;
        Long participantId = 10L;
        SettlementParticipant participant = pendingParticipantWithoutMember(participantId);

        when(participantRepository.findById(participantId)).thenReturn(Optional.of(participant));
        when(remittanceGateway.remit(any())).thenReturn(RemittanceResult.success("TXN_NULL_MEMBER"));

        // when
        RemittanceResponse response = remittanceService.processRemittance(memberId, new RemittanceRequest(participantId));

        // then
        assertThat(response.success()).isTrue();
    }

    // ─── helpers ──────────────────────────────────────────────────────────

    private SettlementParticipant pendingParticipant(Long participantId, Long memberId) {
        SettlementParticipant participant = mock(SettlementParticipant.class);
        Member member = mock(Member.class);
        Settlement settlement = mockSettlement();

        when(member.getId()).thenReturn(memberId);
        when(participant.getMember()).thenReturn(member);
        when(participant.getPaymentStatus()).thenReturn(PaymentStatus.PENDING);
        when(participant.getKakaoUuid()).thenReturn("kakao-uuid-" + memberId);
        when(participant.getTotalAmount()).thenReturn(new BigDecimal("10000"));
        when(participant.getSettlement()).thenReturn(settlement);

        return participant;
    }

    private SettlementParticipant completedParticipant(Long participantId, Long memberId) {
        SettlementParticipant participant = pendingParticipant(participantId, memberId);
        when(participant.getPaymentStatus()).thenReturn(PaymentStatus.CONFIRMED);
        return participant;
    }

    private SettlementParticipant pendingParticipantWithoutMember(Long participantId) {
        SettlementParticipant participant = mock(SettlementParticipant.class);
        Settlement settlement = mockSettlement();

        when(participant.getMember()).thenReturn(null);
        when(participant.getPaymentStatus()).thenReturn(PaymentStatus.PENDING);
        when(participant.getKakaoUuid()).thenReturn("kakao-uuid-no-member");
        when(participant.getTotalAmount()).thenReturn(new BigDecimal("5000"));
        when(participant.getSettlement()).thenReturn(settlement);

        return participant;
    }

    private Settlement mockSettlement() {
        Settlement settlement = mock(Settlement.class);
        when(settlement.getReceiverAccountNumber()).thenReturn("1234567890");
        when(settlement.getReceiverBank()).thenReturn(Bank.KAKA);
        when(settlement.getTitle()).thenReturn("테스트 정산");
        return settlement;
    }
}
