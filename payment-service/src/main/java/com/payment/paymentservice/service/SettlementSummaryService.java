package com.payment.paymentservice.service;

import com.payment.common.domain.Settlement;
import com.payment.common.domain.SettlementStatus;
import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.ai.SettlementSummaryClient;
import com.payment.paymentservice.dto.response.SettlementResponse;
import com.payment.paymentservice.repository.SettlementRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettlementSummaryService {
    private final SettlementRepository repository;
    private final SettlementSummaryClient client;
    private final int maxAttempts;
    public static final int MAX_SUMMARY_LENGTH = 2000;
    private static final Pattern MONEY = Pattern.compile("(?<![0-9.])([0-9]+(?:\\.[0-9]+)?)원");

    public SettlementSummaryService(SettlementRepository repository, SettlementSummaryClient client,
        @Value("${settlement.summary.max-attempts:3}") int maxAttempts) {
        if (maxAttempts < 1 || maxAttempts > 5) throw new IllegalArgumentException("max-attempts must be 1..5");
        this.repository = repository;
        this.client = client;
        this.maxAttempts = maxAttempts;
    }

    @Transactional(readOnly = true)
    public SummaryResult generate(Long id, Long memberId) {
        Settlement settlement = owned(id, memberId);
        List<String> facts = new ArrayList<>();
        facts.add("총액: " + amount(settlement.getTotalAmount()) + "원");
        settlement.getParticipants().forEach(p -> facts.add(p.getNickname() + ": " + amount(p.getTotalAmount()) + "원"));
        String prompt = "제목: " + settlement.getTitle() + "\n" + String.join("\n", facts);
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String summary = client.generate(prompt);
                if (verified(summary, settlement, facts)) return new SummaryResult(summary.trim(), true, attempt);
            } catch (RuntimeException ignored) {
                // API 오류 본문에는 정산 데이터가 포함될 수 있으므로 기록하지 않는다.
            }
        }
        return new SummaryResult(null, false, maxAttempts);
    }

    @Transactional
    public SettlementResponse select(Long id, Long memberId, String summary) {
        Settlement settlement = owned(id, memberId);
        if (summary != null && summary.length() > MAX_SUMMARY_LENGTH)
            throw new CustomException(CustomErrorCode.INVALID_REQUEST);
        if (settlement.getStatus() == SettlementStatus.COMPLETED || settlement.getStatus() == SettlementStatus.CANCELLED)
            throw new CustomException(CustomErrorCode.INVALID_REQUEST);
        settlement.updateNotificationSummary(summary);
        return SettlementResponse.from(settlement);
    }

    private Settlement owned(Long id, Long memberId) {
        Settlement settlement = repository.findByIdWithParticipants(id)
            .orElseThrow(() -> new CustomException(CustomErrorCode.NOT_FOUND));
        if (!settlement.getHost().getId().equals(memberId)) throw new CustomException(CustomErrorCode.FORBIDDEN);
        return settlement;
    }

    private boolean verified(String text, Settlement settlement, List<String> facts) {
        if (text == null || text.isBlank() || text.length() > MAX_SUMMARY_LENGTH) return false;
        String normalized = normalize(text);
        if (!normalized.contains(normalize(settlement.getTitle()))) return false;
        // 이름과 금액을 같은 행에서 대조한다. 부분 문자열 금액(1000/11000)은 허용하지 않는다.
        for (String fact : facts) {
            String wanted = normalize(fact);
            if (text.lines().map(SettlementSummaryService::normalize).noneMatch(wanted::equals)) return false;
        }
        List<BigDecimal> allowed = new ArrayList<>();
        allowed.add(settlement.getTotalAmount());
        settlement.getParticipants().forEach(p -> allowed.add(p.getTotalAmount()));
        var matcher = MONEY.matcher(normalized);
        int moneyCount = 0;
        while (matcher.find()) {
            moneyCount++;
            BigDecimal value = new BigDecimal(matcher.group(1));
            if (allowed.stream().noneMatch(a -> a.compareTo(value) == 0)) return false;
        }
        return moneyCount == facts.size();
    }

    private static String normalize(String value) {
        // Claude가 추가한 강조·인라인 코드 표시는 금액이나 이름 자체를 바꾸지 않는다.
        return value.replace("**", "").replace("__", "").replace("`", "").replaceAll("[\\s,]", "");
    }
    private static String amount(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
    public record SummaryResult(String summary, boolean verified, int attempts) {}
}
