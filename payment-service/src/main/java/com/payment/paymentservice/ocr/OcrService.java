package com.payment.paymentservice.ocr;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class OcrService {

    private final OcrClient ocrClient;

    /**
     * 영수증 이미지를 OCR로 분석하여 총액과 가게명을 추출합니다.
     * 분석 실패 시 OcrResult.empty()를 반환하며 예외를 던지지 않습니다.
     * 추출 결과는 사용자가 정산 생성 전 수동으로 수정할 수 있습니다.
     */
    public OcrResult analyzeReceipt(String imageUrl) {
        if (imageUrl == null || imageUrl.isBlank()) {
            return OcrResult.empty();
        }

        log.info("Analyzing receipt image: {}", imageUrl);
        OcrResult result = ocrClient.analyze(imageUrl);

        if (result.hasAmount()) {
            log.info("OCR success: storeName={}, amount={}, confidence={}",
                result.storeName(), result.totalAmount(), result.confidence());
        } else {
            log.warn("OCR analysis returned no amount for imageUrl={}", imageUrl);
        }

        return result;
    }
}
