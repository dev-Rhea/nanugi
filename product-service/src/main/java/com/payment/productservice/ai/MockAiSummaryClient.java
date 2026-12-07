package com.payment.productservice.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * AI 요약 Mock 구현체 (anthropic.api-key 미설정 시 fallback)
 */
@Slf4j
@Component
@ConditionalOnMissingBean(AiSummaryClient.class)
public class MockAiSummaryClient implements AiSummaryClient {

    @Override
    public AiSummaryResult summarize(String productName, String description) {
        log.info("MockAiSummaryClient: anthropic.api-key가 설정되지 않아 Mock 요약을 반환합니다. product={}", productName);

        String preview = description != null && description.length() > 60
            ? description.substring(0, 60) + "..."
            : description;

        return AiSummaryResult.success("[AI 요약 미설정] " + productName + " - " + preview);
    }
}