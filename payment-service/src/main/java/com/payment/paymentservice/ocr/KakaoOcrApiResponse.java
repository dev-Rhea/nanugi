package com.payment.paymentservice.ocr;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Kakao Vision OCR API 응답 구조.
 * POST https://dapi.kakao.com/v2/vision/text/ocr
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record KakaoOcrApiResponse(
    @JsonProperty("result") List<RecognitionResult> result
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RecognitionResult(
        @JsonProperty("recognition_words") List<String> recognitionWords
    ) {}
}
