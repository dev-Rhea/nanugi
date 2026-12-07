package com.payment.productservice.ai;

/**
 * AI 상품 요약 인터페이스
 * 실제 구현: ClaudeAiSummaryClient (anthropic.api-key 설정 시 자동 활성화)
 * 개발/테스트: MockAiSummaryClient (fallback)
 */
public interface AiSummaryClient {

    AiSummaryResult summarize(String productName, String description);

    record AiSummaryResult(boolean success, String summary, String errorMessage) {

        public static AiSummaryResult success(String summary) {
            return new AiSummaryResult(true, summary, null);
        }

        public static AiSummaryResult failure(String errorMessage) {
            return new AiSummaryResult(false, null, errorMessage);
        }
    }
}