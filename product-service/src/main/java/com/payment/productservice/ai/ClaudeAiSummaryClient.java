package com.payment.productservice.ai;

import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Claude Haiku 기반 AI 요약 구현체
 * anthropic.api-key 프로퍼티가 비어있지 않은 경우에만 활성화됩니다.
 */
@Slf4j
@Component
@ConditionalOnExpression("'${anthropic.api-key:}'.length() > 0")
public class ClaudeAiSummaryClient implements AiSummaryClient {

    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final String MODEL = "claude-haiku-4-5-20251001";
    private static final int MAX_TOKENS = 256;

    private final RestClient restClient;

    public ClaudeAiSummaryClient(
        RestClient.Builder restClientBuilder,
        @Value("${anthropic.api-key}") String apiKey
    ) {
        this.restClient = restClientBuilder
            .baseUrl("https://api.anthropic.com")
            .defaultHeader("x-api-key", apiKey)
            .defaultHeader("anthropic-version", ANTHROPIC_VERSION)
            .defaultHeader("content-type", "application/json")
            .build();
    }

    @Override
    public AiSummaryResult summarize(String productName, String description) {
        if (description == null || description.isBlank()) {
            return AiSummaryResult.failure("상품 설명이 없어 요약할 수 없습니다");
        }

        try {
            Map<String, Object> requestBody = Map.of(
                "model", MODEL,
                "max_tokens", MAX_TOKENS,
                "messages", List.of(
                    Map.of("role", "user", "content", buildPrompt(productName, description))
                )
            );

            AnthropicResponse response = restClient.post()
                .uri("/v1/messages")
                .body(requestBody)
                .retrieve()
                .body(AnthropicResponse.class);

            if (response == null || response.content() == null || response.content().isEmpty()) {
                return AiSummaryResult.failure("Claude API 응답이 비어있습니다");
            }

            String summary = response.content().get(0).text();
            log.info("AI 요약 완료: product={}", productName);
            return AiSummaryResult.success(summary);

        } catch (Exception e) {
            log.error("AI 요약 실패: product={}, error={}", productName, e.getMessage());
            return AiSummaryResult.failure("AI 요약 실패: " + e.getMessage());
        }
    }

    private String buildPrompt(String productName, String description) {
        return String.format("""
            상품명: %s
            상품 설명: %s

            위 상품을 공동구매 참여자들이 이해하기 쉽게 2~3문장으로 한국어로 요약해주세요.
            핵심 특징과 공동구매 시 장점에 초점을 맞춰주세요.
            요약문만 출력하고 다른 설명은 하지 마세요.
            """, productName, description);
    }

    record AnthropicResponse(List<ContentBlock> content) {}

    record ContentBlock(String type, String text) {}
}
