package com.payment.paymentservice.controller;

import com.payment.paymentservice.dto.request.OcrAnalyzeRequest;
import com.payment.paymentservice.dto.response.OcrAnalyzeResponse;
import com.payment.paymentservice.ocr.OcrResult;
import com.payment.paymentservice.ocr.OcrService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 영수증 OCR 분석 엔드포인트.
 * 이미지 URL을 받아 총액과 가게명을 추출합니다.
 * 추출 결과는 사용자가 정산 생성 전 수동으로 수정할 수 있습니다.
 */
@RestController
@RequestMapping("/api/settlements/ocr")
@RequiredArgsConstructor
public class OcrController {

    private final OcrService ocrService;

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/analyze")
    public ResponseEntity<OcrAnalyzeResponse> analyzeReceipt(
        @Valid @RequestBody OcrAnalyzeRequest request) {
        OcrResult result = ocrService.analyzeReceipt(request.imageUrl());
        return ResponseEntity.ok(OcrAnalyzeResponse.from(result));
    }
}
