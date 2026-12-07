package com.payment.paymentservice.ocr;

/**
 * OCR 제공자 추상화 인터페이스.
 * 개발 환경: MockOcrClient
 * 운영 환경: KakaoOcrClient (또는 Naver CLOVA 등 교체 가능)
 */
public interface OcrClient {

    /**
     * 이미지 URL을 받아 OCR 분석을 수행합니다.
     *
     * @param imageUrl 분석할 영수증 이미지 URL
     * @return OCR 분석 결과 (인식 실패 시 OcrResult.empty() 반환)
     */
    OcrResult analyze(String imageUrl);
}
