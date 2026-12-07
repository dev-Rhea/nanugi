package com.payment.authservice.notification;

import com.payment.authservice.client.KakaoApiClient;
import com.payment.authservice.dto.KakaoMessageResponse;
import com.payment.authservice.notification.SettlementNotificationMessage.Recipient;
import com.payment.authservice.repository.MemberRepository;
import com.payment.common.domain.Bank;
import com.payment.common.domain.Member;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 방장의 카카오 액세스 토큰으로 정산 참가자에게 친구 메시지를 보낸다.
 *
 * <p>참가자마다 금액이 달라 한 명씩 보낸다. 한 명에게 실패해도 나머지는 계속 보내고,
 * 실패한 uuid를 결과로 돌려준다. 이벤트 전체를 재시도하지 않는다.
 *
 * <p>컨슈머 리밸런스나 재기동으로 같은 이벤트가 다시 전달될 수 있으므로, 보내기 전에
 * Redis에 (eventId, uuid) 발송 기록을 SETNX로 선점한다. 이미 기록이 있으면 건너뛰고,
 * 발송에 실패하면 기록을 지워 Outbox 재발행 때 다시 보낼 수 있게 한다.
 * Redis에 접근할 수 없으면 알림 누락보다 중복이 낫다고 보고 그대로 보낸다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SettlementKakaoNotifier {

    private final KakaoApiClient kakaoApiClient;
    private final MemberRepository memberRepository;
    private final KakaoTextTemplate kakaoTextTemplate;
    private final RedisTemplate<String, String> redisTemplate;

    private static final String NOTIFIED_KEY_PREFIX = "kakao-notified:";
    private static final Duration NOTIFIED_TTL = Duration.ofDays(7);

    @Transactional(readOnly = true)
    public NotificationResult notifySettlementRequest(SettlementNotificationMessage message) {
        String account = formatAccount(message.bank(), message.accountNumber());
        return send(message, recipient -> """
            💰 정산 요청

            %s님이 정산을 요청했어요.

            %s님의 정산 금액: %s원
            %s""".formatted(
            message.hostName(), recipient.nickname(), formatAmount(recipient.amount()), account));
    }

    @Transactional(readOnly = true)
    public NotificationResult notifySettlementReminder(SettlementNotificationMessage message) {
        return send(message, recipient -> """
            ⏰ 정산 입금 알림

            %s님의 정산이 아직 입금 전이에요.

            %s님의 정산 금액: %s원""".formatted(
            message.hostName(), recipient.nickname(), formatAmount(recipient.amount())));
    }

    private NotificationResult send(SettlementNotificationMessage message, Function<Recipient, String> textOf) {
        Optional<String> token = memberRepository.findById(message.hostId())
            .map(Member::getKakaoAccessToken)
            .filter(StringUtils::hasText);

        if (token.isEmpty()) {
            String reason = "방장의 카카오 토큰이 없어 알림을 보내지 못했습니다(다시 로그인 필요)";
            log.warn("{}: settlementId={}, hostId={}", reason, message.settlementId(), message.hostId());
            return NotificationResult.skipped(reason);
        }

        String authorization = "Bearer " + token.get();
        String link = kakaoTextTemplate.settlementUrl(message.shareToken());
        int sent = 0;
        int alreadySent = 0;
        List<String> failed = new ArrayList<>();

        for (Recipient recipient : message.participants()) {
            String claimKey = claimKey(message.eventId(), recipient.uuid());
            if (claimKey != null && !claim(claimKey)) {
                alreadySent++;
                continue;
            }
            if (sendTo(authorization, recipient, textOf.apply(recipient), link)) {
                sent++;
            } else {
                failed.add(recipient.uuid());
                release(claimKey);
            }
        }

        log.info("Settlement kakao notification: settlementId={}, sent={}, alreadySent={}, failed={}",
            message.settlementId(), sent, alreadySent, failed.size());
        return new NotificationResult(sent, alreadySent, List.copyOf(failed), null);
    }

    private static String claimKey(String eventId, String uuid) {
        return StringUtils.hasText(eventId) ? NOTIFIED_KEY_PREFIX + eventId + ":" + uuid : null;
    }

    /** 처음 보내는 참가자면 true. Redis 오류 시에는 보내도록 true를 돌려준다. */
    private boolean claim(String key) {
        try {
            return !Boolean.FALSE.equals(redisTemplate.opsForValue().setIfAbsent(key, "1", NOTIFIED_TTL));
        } catch (Exception e) {
            log.warn("Failed to check kakao notification record, sending anyway: key={}, error={}", key, e.getMessage());
            return true;
        }
    }

    private void release(String key) {
        if (key == null) {
            return;
        }
        try {
            redisTemplate.delete(key);
        } catch (Exception e) {
            log.warn("Failed to release kakao notification record: key={}, error={}", key, e.getMessage());
        }
    }

    private boolean sendTo(String authorization, Recipient recipient, String text, String link) {
        try {
            KakaoMessageResponse response = kakaoApiClient.sendMessage(
                authorization,
                "[\"" + recipient.uuid() + "\"]",
                kakaoTextTemplate.build(text, link)
            );
            List<String> succeeded = response != null ? response.successfulReceiverUuids() : null;
            return succeeded != null && succeeded.contains(recipient.uuid());
        } catch (Exception e) {
            // 메시지 본문에는 계좌번호가 있으므로 로그에는 uuid와 오류만 남긴다.
            log.error("Failed to send kakao message: uuid={}, error={}", recipient.uuid(), e.getMessage());
            return false;
        }
    }

    private static String formatAmount(BigDecimal amount) {
        return amount == null ? "-" : "%,d".formatted(amount.toBigInteger());
    }

    private static String formatAccount(String bank, String accountNumber) {
        if (!StringUtils.hasText(accountNumber)) {
            return "입금 계좌는 정산 링크에서 확인해주세요.";
        }
        return "입금 계좌: " + bankName(bank) + " " + accountNumber;
    }

    private static String bankName(String bank) {
        if (!StringUtils.hasText(bank)) {
            return "";
        }
        try {
            return Bank.valueOf(bank).getBankName();
        } catch (IllegalArgumentException e) {
            return bank;
        }
    }
}
