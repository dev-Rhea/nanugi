package com.payment.paymentservice.ocr;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 개발/테스트용 Mock OCR 클라이언트.
 * 운영 환경에서는 KakaoOcrClient가 사용됩니다.
 */
@Slf4j
@Component
@Profile("!production")
public class MockOcrClient implements OcrClient {

    @Override
    public OcrResult analyze(String imageUrl) {
        log.info("Mock OCR analyzing image: {}", imageUrl);

        return new OcrResult(
            new BigDecimal("45000"),
            "스타벅스 강남점",
            LocalDateTime.now().minusHours(2),
            0.95
        );
    }
}
