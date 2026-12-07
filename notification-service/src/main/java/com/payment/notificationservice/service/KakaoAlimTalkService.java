package com.payment.notificationservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.notificationservice.client.AuthServiceClient;
import com.payment.notificationservice.client.KakaoMessageClient;
import com.payment.notificationservice.domain.NotificationLog;
import com.payment.notificationservice.domain.NotificationLog.NotificationType;
import com.payment.notificationservice.dto.SettlementNotificationEvent;
import com.payment.notificationservice.dto.SettlementReminderEvent;
import com.payment.notificationservice.repository.NotificationLogRepository;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class KakaoAlimTalkService {
    private final KakaoMessageClient kakaoMessageClient;
    private final AuthServiceClient authServiceClient;
    private final NotificationTemplateService templateService;
    private final NotificationLogRepository logRepository;
    private final ObjectMapper objectMapper;
    private final NotificationDeduplicator deduplicator;

    @Value("${internal.service-key}")
    private String internalServiceKey;

    public void sendSettlementRequest(SettlementNotificationEvent event) {
        send(event.getEventId(), event.getSettlementId(), event.getHostId(), event.getHostName(),
            event.getBank(), event.getAccountNumber(), event.getShareToken(), event.getSummary(),
            NotificationType.SETTLEMENT_REQUEST, event.getParticipants().stream()
                .map(p -> new Recipient(p.getUuid(), p.getNickname(), p.getAmount())).toList());
    }

    public void sendPaymentReminder(SettlementReminderEvent event) {
        send(event.getEventId(), event.getSettlementId(), event.getHostId(), event.getHostName(),
            event.getBank(), event.getAccountNumber(), event.getShareToken(), event.getSummary(),
            NotificationType.PAYMENT_REMINDER, event.getParticipants().stream()
                .map(p -> new Recipient(p.getUuid(), p.getNickname(), p.getAmount())).toList());
    }

    private void send(String eventId, Long settlementId, Long hostId, String hostName,
        String bank, String accountNumber, String shareToken, String summary,
        NotificationType type, List<Recipient> recipients) {
        String token;
        try {
            var response = authServiceClient.getKakaoToken(internalServiceKey, hostId);
            token = response == null ? null : response.kakaoAccessToken();
        } catch (Exception e) {
            throw new IllegalStateException("Host token unavailable");
        }
        if (token == null || token.isBlank()) throw new IllegalStateException("Host token unavailable");
        int failed = 0;
        for (Recipient recipient : recipients) {
            var claim = deduplicator.claim(eventId, recipient.uuid());
            if (claim.state() == NotificationDeduplicator.State.SENT) continue;
            if (claim.state() == NotificationDeduplicator.State.BUSY) { failed++; continue; }
            NotificationLog entry = NotificationLog.builder().settlementId(settlementId)
                .recipientUuid(recipient.uuid()).recipientNickname(recipient.nickname()).type(type).build();
            boolean sent = false;
            try {
                String template = type == NotificationType.PAYMENT_REMINDER
                    ? templateService.buildPaymentReminderTemplate(hostName, recipient.amount(), bank, accountNumber, shareToken)
                    : templateService.buildSettlementRequestTemplate(hostName, recipient.amount(), bank, accountNumber, shareToken, summary);
                var response = kakaoMessageClient.sendToFriends("Bearer " + token,
                    objectMapper.writeValueAsString(List.of(recipient.uuid())), template);
                sent = response != null && response.resultCode() == 0
                    && response.successfulReceiverUuids() != null
                    && response.successfulReceiverUuids().contains(recipient.uuid());
            } catch (Exception ignored) {
                // 외부 API 오류 본문에는 토큰 또는 계좌 정보가 포함될 수 있다.
            }
            if (sent) {
                deduplicator.complete(claim);
                entry.markSent();
            } else {
                failed++;
                entry.markFailed("Kakao delivery failed");
                deduplicator.release(claim);
            }
            // 외부 호출을 감싼 DB 트랜잭션 대신 참가자별로 저장한다.
            logRepository.save(entry);
        }
        if (failed > 0) throw new IllegalStateException("Kakao delivery failed for " + failed + " recipient(s)");
    }

    private record Recipient(String uuid, String nickname, BigDecimal amount) {}
}
