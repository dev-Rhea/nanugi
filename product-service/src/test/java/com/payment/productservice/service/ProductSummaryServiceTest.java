package com.payment.productservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.payment.productservice.ai.AiSummaryClient;
import com.payment.productservice.ai.AiSummaryClient.AiSummaryResult;
import com.payment.productservice.service.ProductCrawlerService.CrawlResult;
import com.payment.productservice.service.ProductSummaryService.SummaryResult;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * ProductSummaryService 단위 테스트.
 *
 * 검증 포인트:
 *  1. 크롤링 성공 + AI 요약 성공 → aiSummary 포함된 완전한 응답
 *  2. 크롤링 실패 → 즉시 failure 반환, AI 미호출
 *  3. 크롤링 성공 + AI 요약 실패 → aiSummary=null이지만 크롤링 결과는 반환 (graceful degradation)
 *  4. 상품 설명 없으면 AI 요약 결과는 null (AiSummaryClient가 failure 반환)
 */
class ProductSummaryServiceTest {

    private ProductCrawlerService crawlerService;
    private AiSummaryClient aiSummaryClient;
    private ProductSummaryService productSummaryService;

    @BeforeEach
    void setUp() {
        crawlerService = mock(ProductCrawlerService.class);
        aiSummaryClient = mock(AiSummaryClient.class);
        productSummaryService = new ProductSummaryService(crawlerService, aiSummaryClient);
    }

    @Test
    @DisplayName("크롤링 성공 + AI 요약 성공 → 전체 정보 포함 응답")
    void crawlAndSummarize_bothSucceed_fullResponse() {
        // given
        String url = "https://example.com/product/123";
        CrawlResult crawlResult = successCrawlResult("갤럭시 버즈 3", "고음질 무선 이어폰", BigDecimal.valueOf(189000));
        String aiSummary = "삼성 갤럭시 버즈 3는 고음질 무선 이어폰으로, 공동구매 시 정가 대비 20% 절감이 가능합니다.";

        when(crawlerService.crawlProduct(url)).thenReturn(crawlResult);
        when(aiSummaryClient.summarize(anyString(), anyString())).thenReturn(AiSummaryResult.success(aiSummary));

        // when
        SummaryResult result = productSummaryService.crawlAndSummarize(url);

        // then
        assertThat(result.success()).isTrue();
        assertThat(result.crawlResult().productName()).isEqualTo("갤럭시 버즈 3");
        assertThat(result.aiSummary()).isEqualTo(aiSummary);
        verify(aiSummaryClient).summarize("갤럭시 버즈 3", "고음질 무선 이어폰");
    }

    @Test
    @DisplayName("크롤링 실패 → SummaryResult.failure 반환, AI 요약 미호출")
    void crawlAndSummarize_crawlFails_noAiCall() {
        // given
        String url = "https://example.com/invalid-product";
        CrawlResult failResult = CrawlResult.failure("상품 페이지를 찾을 수 없습니다");

        when(crawlerService.crawlProduct(url)).thenReturn(failResult);

        // when
        SummaryResult result = productSummaryService.crawlAndSummarize(url);

        // then
        assertThat(result.success()).isFalse();
        assertThat(result.error()).isEqualTo("상품 페이지를 찾을 수 없습니다");
        assertThat(result.aiSummary()).isNull();
        verify(aiSummaryClient, never()).summarize(any(), any());
    }

    @Test
    @DisplayName("크롤링 성공 + AI 요약 실패 → 크롤링 결과 반환, aiSummary=null (graceful degradation)")
    void crawlAndSummarize_aiSummaryFails_returnsWithoutSummary() {
        // given
        String url = "https://example.com/product/456";
        CrawlResult crawlResult = successCrawlResult("나이키 에어포스", "클래식 스니커즈", BigDecimal.valueOf(129000));

        when(crawlerService.crawlProduct(url)).thenReturn(crawlResult);
        when(aiSummaryClient.summarize(anyString(), anyString()))
            .thenReturn(AiSummaryResult.failure("API 호출 한도 초과"));

        // when
        SummaryResult result = productSummaryService.crawlAndSummarize(url);

        // then
        assertThat(result.success()).isTrue();  // 크롤링은 성공
        assertThat(result.crawlResult().productName()).isEqualTo("나이키 에어포스");
        assertThat(result.aiSummary()).isNull();  // AI 요약만 없음
    }

    @Test
    @DisplayName("크롤링 성공 + AI 요약 호출 시 상품명과 설명이 올바르게 전달된다")
    void crawlAndSummarize_aiSummaryCalledWithCorrectArgs() {
        // given
        String url = "https://example.com/product/789";
        String productName = "에어팟 프로 2세대";
        String description = "액티브 노이즈 캔슬링, 공간 음향 지원";
        CrawlResult crawlResult = successCrawlResult(productName, description, BigDecimal.valueOf(329000));

        when(crawlerService.crawlProduct(url)).thenReturn(crawlResult);
        when(aiSummaryClient.summarize(productName, description))
            .thenReturn(AiSummaryResult.success("애플 에어팟 프로 2세대 요약"));

        // when
        productSummaryService.crawlAndSummarize(url);

        // then
        verify(aiSummaryClient).summarize(productName, description);
    }

    // ─── helpers ──────────────────────────────────────────────────────────

    private CrawlResult successCrawlResult(String name, String description, BigDecimal price) {
        return CrawlResult.success(name, price, "https://image.example.com/product.jpg",
            description, "https://example.com/product", "example.com");
    }
}
