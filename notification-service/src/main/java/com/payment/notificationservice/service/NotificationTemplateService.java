package com.payment.notificationservice.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 카카오 메시지 템플릿 생성 서비스.
 * 정산 요청, 입금 확인, 미입금 독촉 3가지 유형을 지원합니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationTemplateService {

    private final ObjectMapper objectMapper;

    @Value("${app.base-url:http://localhost:3000}")
    private String appBaseUrl;

    /**
     * 정산 요청 템플릿 - 참가자에게 발송
     */
    public String buildSettlementRequestTemplate(String hostName, BigDecimal amount,
                                                  String bank, String accountNumber,
                                                  String shareToken) {
        return buildSettlementRequestTemplate(hostName, amount, bank, accountNumber, shareToken, null);
    }

    public String buildSettlementRequestTemplate(String hostName, BigDecimal amount,
        String bank, String accountNumber, String shareToken, String summary) {
        Map<String, Object> template = Map.of(
            "object_type", "feed",
            "content", Map.of(
                "title", hostName + "님이 정산을 요청했습니다",
                "description", limitDescription(String.format("금액: %s원\n계좌: %s %s",
                    formatAmount(amount), bankName(bank), displayAccount(accountNumber))
                    + (summary == null || summary.isBlank() ? "" : "\n" + summary)),
                "image_url", appBaseUrl + "/images/nanugi-logo.png",
                "link", Map.of(
                    "web_url", appBaseUrl + "/settlement/" + shareToken,
                    "mobile_web_url", appBaseUrl + "/settlement/" + shareToken
                )
            ),
            "buttons", new Object[]{Map.of(
                "title", "정산 내역 확인",
                "link", Map.of(
                    "web_url", appBaseUrl + "/settlement/" + shareToken,
                    "mobile_web_url", appBaseUrl + "/settlement/" + shareToken
                )
            )}
        );
        return serialize(template);
    }

    /**
     * 미입금 독촉 템플릿 - 미납 참가자에게 발송
     */
    public String buildPaymentReminderTemplate(String hostName, BigDecimal amount,
                                                String bank, String accountNumber,
                                                String shareToken) {
        Map<String, Object> template = Map.of(
            "object_type", "feed",
            "content", Map.of(
                "title", "[미입금 알림] " + hostName + "님의 정산",
                "description", String.format("아직 입금이 확인되지 않았습니다.\n금액: %s원\n계좌: %s %s",
                    formatAmount(amount), bankName(bank), displayAccount(accountNumber)),
                "image_url", appBaseUrl + "/images/nanugi-logo.png",
                "link", Map.of(
                    "web_url", appBaseUrl + "/settlement/" + shareToken,
                    "mobile_web_url", appBaseUrl + "/settlement/" + shareToken
                )
            ),
            "buttons", new Object[]{Map.of(
                "title", "입금하기",
                "link", Map.of(
                    "web_url", appBaseUrl + "/settlement/" + shareToken,
                    "mobile_web_url", appBaseUrl + "/settlement/" + shareToken
                )
            )}
        );
        return serialize(template);
    }

    private String limitDescription(String text) {
        return text.length() <= 200 ? text : text.substring(0, 199) + "…";
    }

    private String bankName(String bank) {
        if (bank == null || bank.isBlank()) return "공유 페이지에서 확인";
        try { return com.payment.common.domain.Bank.valueOf(bank).getBankName(); }
        catch (IllegalArgumentException e) { return bank; }
    }

    private String formatAmount(BigDecimal amount) {
        if (amount == null) return "0";
        return new java.text.DecimalFormat("#,##0.################",
            java.text.DecimalFormatSymbols.getInstance(java.util.Locale.KOREA)).format(amount);
    }

    private String displayAccount(String accountNumber) {
        return accountNumber == null || accountNumber.isBlank() ? "공유 페이지에서 확인" : accountNumber;
    }

    private String serialize(Map<String, Object> template) {
        try {
            return objectMapper.writeValueAsString(template);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kakao template serialization failed");
        }
    }
}
