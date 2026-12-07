package com.payment.paymentservice.ocr;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * OCR 분석 결과.
 * totalAmount와 storeName이 핵심 추출 항목이며,
 * 사용자가 최종 정산 생성 전 수동으로 수정할 수 있습니다.
 */
public record OcrResult(
    BigDecimal totalAmount,
    String storeName,
    LocalDateTime transactionDate,
    double confidence
) {
    public static OcrResult empty() {
        return new OcrResult(null, null, null, 0.0);
    }

    public boolean hasAmount() {
        return totalAmount != null && totalAmount.compareTo(BigDecimal.ZERO) > 0;
    }
}
