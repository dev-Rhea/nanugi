package com.payment.authservice.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.util.List;

/**
 * payment-service의 SettlementNotificationEvent / SettlementReminderEvent를 받는 모양.
 * 재촉 이벤트에는 bank, accountNumber가 없으므로 null이다.
 * eventId는 발행 시 한 번 정해지고 Outbox 재발행에도 유지되어, 중복 발송을 막는 데 쓴다.
 * shareToken은 메시지 링크를 정산 공유 페이지로 연결하는 데 쓴다.
 * eventId, shareToken 도입 전에 쌓인 이벤트에서는 null일 수 있다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SettlementNotificationMessage(
    String eventId,
    Long settlementId,
    String shareToken,
    Long hostId,
    String hostName,
    String bank,
    String accountNumber,
    List<Recipient> participants
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Recipient(String uuid, String nickname, BigDecimal amount) {}
}
