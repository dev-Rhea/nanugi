package com.payment.paymentservice.dto.response;

import com.payment.paymentservice.ocr.OcrResult;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OcrAnalyzeResponse(
    BigDecimal totalAmount,
    String storeName,
    LocalDateTime transactionDate,
    double confidence,
    boolean success
) {
    public static OcrAnalyzeResponse from(OcrResult result) {
        return new OcrAnalyzeResponse(
            result.totalAmount(),
            result.storeName(),
            result.transactionDate(),
            result.confidence(),
            result.hasAmount()
        );
    }
}
