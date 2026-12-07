package com.payment.authservice.notification;

import java.util.List;

/**
 * 카카오 메시지 발송 결과.
 *
 * @param sentCount        이번에 카카오가 수신 성공으로 응답한 참가자 수
 * @param alreadySentCount 같은 이벤트로 이미 받은 적이 있어 건너뛴 참가자 수
 * @param failedUuids   발송에 실패한 참가자 uuid
 * @param skippedReason 아예 보내지 못했을 때의 사유(방장 없음, 토큰 없음). 보냈다면 null
 */
public record NotificationResult(int sentCount, int alreadySentCount, List<String> failedUuids,
    String skippedReason) {

    public static NotificationResult skipped(String reason) {
        return new NotificationResult(0, 0, List.of(), reason);
    }
}
