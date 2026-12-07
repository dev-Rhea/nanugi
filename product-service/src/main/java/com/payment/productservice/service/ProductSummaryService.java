package com.payment.productservice.service;

import com.payment.productservice.ai.AiSummaryClient;
import com.payment.productservice.ai.AiSummaryClient.AiSummaryResult;
import com.payment.productservice.service.ProductCrawlerService.CrawlResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductSummaryService {

    private final ProductCrawlerService crawlerService;
    private final AiSummaryClient aiSummaryClient;

    /**
     * URL에서 상품을 크롤링하고 AI 요약을 생성합니다.
     */
    public SummaryResult crawlAndSummarize(String url) {
        CrawlResult crawlResult = crawlerService.crawlProduct(url);

        if (!crawlResult.success()) {
            log.warn("크롤링 실패: url={}, error={}", url, crawlResult.error());
            return SummaryResult.failure(crawlResult.error());
        }

        AiSummaryResult aiResult = aiSummaryClient.summarize(
            crawlResult.productName(),
            crawlResult.productDescription()
        );

        String summary = aiResult.success() ? aiResult.summary() : null;

        if (!aiResult.success()) {
            log.warn("AI 요약 실패 (크롤링 결과는 정상 반환): error={}", aiResult.errorMessage());
        }

        return SummaryResult.success(crawlResult, summary);
    }

    public record SummaryResult(
        boolean success,
        CrawlResult crawlResult,
        String aiSummary,
        String error
    ) {
        public static SummaryResult success(CrawlResult crawlResult, String aiSummary) {
            return new SummaryResult(true, crawlResult, aiSummary, null);
        }

        public static SummaryResult failure(String error) {
            return new SummaryResult(false, null, null, error);
        }
    }
}
