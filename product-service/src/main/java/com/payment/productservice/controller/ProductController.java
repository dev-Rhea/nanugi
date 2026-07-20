package com.payment.productservice.controller;

import com.payment.productservice.dto.request.CrawlProductRequest;
import com.payment.productservice.dto.response.CrawlProductResponse;
import com.payment.productservice.service.ProductCrawlerService;
import com.payment.productservice.service.ProductCrawlerService.CrawlResult;
import com.payment.productservice.service.ProductSummaryService;
import com.payment.productservice.service.ProductSummaryService.SummaryResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductCrawlerService crawlerService;
    private final ProductSummaryService productSummaryService;

    /**
     * URL에서 상품 정보 크롤링
     */
    @PostMapping("/crawl")
    public ResponseEntity<CrawlProductResponse> crawlProduct(
        @RequestBody CrawlProductRequest request) {
        CrawlResult result = crawlerService.crawlProduct(request.getUrl());
        return ResponseEntity.ok(CrawlProductResponse.from(result));
    }

    /**
     * URL에서 상품 정보 크롤링 + AI 요약
     */
    @PostMapping("/crawl/summarize")
    public ResponseEntity<CrawlProductResponse> crawlAndSummarize(
        @RequestBody CrawlProductRequest request) {
        SummaryResult result = productSummaryService.crawlAndSummarize(request.getUrl());

        if (!result.success()) {
            return ResponseEntity.ok(CrawlProductResponse.builder()
                .success(false)
                .error(result.error())
                .build());
        }

        return ResponseEntity.ok(CrawlProductResponse.from(result.crawlResult(), result.aiSummary()));
    }
}
