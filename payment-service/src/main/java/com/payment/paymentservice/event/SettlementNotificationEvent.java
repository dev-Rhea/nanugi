package com.payment.paymentservice.event;

import java.math.BigDecimal;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SettlementNotificationEvent {

    private String eventId; // 발행마다 한 번 정해지고 Outbox 재발행에도 유지된다(수신 측 중복 발송 방지)
    private Long settlementId;
    private String shareToken; // 수신 측이 메시지 링크를 정산 공유 페이지로 연결하는 데 쓴다
    private Long hostId;
    private String hostName;
    private String bank;
    private String accountNumber;
    private List<ParticipantInfo> participants;

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParticipantInfo {
        private String uuid;
        private String nickname;
        private BigDecimal amount;
    }
}
