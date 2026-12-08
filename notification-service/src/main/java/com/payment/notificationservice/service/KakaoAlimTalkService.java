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
        recipients = recipients.stream().filter(recipient -> logEntry(eventId,settlementId,recipient,type).getStatus()
            != NotificationLog.NotificationStatus.SENT).toList();
        if (recipients.isEmpty()) return;
        String token;
        try {
            var response = authServiceClient.getKakaoToken(internalServiceKey, hostId);
            token = response == null ? null : response.kakaoAccessToken();
        } catch (Exception e) {
            token = null;
        }
        if (token == null || token.isBlank()) {
            for (Recipient recipient : recipients) {
                var entry = logEntry(eventId,settlementId,recipient,type);
                if (entry.getStatus() == NotificationLog.NotificationStatus.SENT) continue;
                entry.beginAttempt();
                entry.markFailed("Host token unavailable");
                logRepository.save(entry);
            }
            throw new IllegalStateException("Host token unavailable");
        }
        int failed = 0;
        for (Recipient recipient : recipients) {
            NotificationLog entry = logEntry(eventId,settlementId,recipient,type);
            if (entry.getStatus() == NotificationLog.NotificationStatus.SENT) continue;
            NotificationDeduplicator.Claim claim;
            try { claim = deduplicator.claim(eventId, recipient.uuid()); }
            catch (Exception e) {
                entry.markFailed("Delivery deferred: Redis unavailable");
                logRepository.save(entry);
                failed++; continue;
            }
            if (claim.state() == NotificationDeduplicator.State.SENT) {
                entry.markSent(); logRepository.save(entry); continue;
            }
            if (claim.state() == NotificationDeduplicator.State.BUSY) { failed++; continue; }
            entry.beginAttempt();
            entry = logRepository.saveAndFlush(entry);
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
                entry.markSent();
                logRepository.save(entry);
                deduplicator.complete(claim);
            } else {
                failed++;
                entry.markFailed("Kakao delivery failed");
                logRepository.save(entry);
                deduplicator.release(claim);
            }
        }
        if (failed > 0) throw new IllegalStateException("Kakao delivery failed for " + failed + " recipient(s)");
    }

    private NotificationLog logEntry(String eventId,Long settlementId,Recipient recipient,NotificationType type) {
        return logRepository.findByEventIdAndRecipientUuid(eventId,recipient.uuid()).orElseGet(() ->
            NotificationLog.builder().eventId(eventId).settlementId(settlementId)
                .recipientUuid(recipient.uuid()).recipientNickname(recipient.nickname()).type(type).build());
    }

    private record Recipient(String uuid, String nickname, BigDecimal amount) {}
}
