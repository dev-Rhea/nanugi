package com.payment.paymentservice.ocr;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

/**
 * 카카오 Vision API 기반 OCR 클라이언트.
 * 이미지 URL에서 바이트를 다운로드하여 Kakao Vision API에 전달합니다.
 */
@Slf4j
@Component
@Profile("production")
@RequiredArgsConstructor
public class KakaoOcrClient implements OcrClient {

    private static final String KAKAO_OCR_URL = "https://dapi.kakao.com/v2/vision/text/ocr";
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d{4,})원?");
    private static final Pattern STORE_PATTERN = Pattern.compile("^[가-힣a-zA-Z0-9\\s]{2,20}$");

    private final ObjectMapper objectMapper;

    @Value("${ocr.kakao.app-key}")
    private String kakaoAppKey;

    @Override
    public OcrResult analyze(String imageUrl) {
        try {
            byte[] imageBytes = downloadImage(imageUrl);
            String ocrText = callKakaoOcr(imageBytes);
            return parseReceiptText(ocrText);
        } catch (Exception e) {
            log.error("OCR analysis failed for imageUrl={}: {}", imageUrl, e.getMessage());
            return OcrResult.empty();
        }
    }

    private void validateImageUrl(String imageUrl) {
        try {
            java.net.URI uri = java.net.URI.create(imageUrl);
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                throw new IllegalArgumentException("허용되지 않는 URL 스킴입니다: " + scheme);
            }
            String host = uri.getHost();
            if (host == null) throw new IllegalArgumentException("유효하지 않은 URL입니다.");
            // 내부 IP 차단 (SSRF 방지)
            if (host.equals("localhost") || host.equals("127.0.0.1")
                || host.startsWith("10.") || host.startsWith("192.168.")
                || host.startsWith("172.16.") || host.equals("169.254.169.254")) {
                throw new IllegalArgumentException("내부 네트워크 접근이 차단됐습니다.");
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("유효하지 않은 이��지 URL입니다.", e);
        }
    }

    private byte[] downloadImage(String imageUrl) {
        validateImageUrl(imageUrl);

        RestTemplate restTemplate = new RestTemplate();
        // 최대 10MB 제한
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        ResponseEntity<byte[]> response = restTemplate.exchange(
            imageUrl, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
        byte[] body = response.getBody();
        if (body == null) throw new IllegalStateException("Empty image response");
        if (body.length > 10 * 1024 * 1024) {
            throw new IllegalArgumentException("이미지 크기가 10MB를 초과합니다.");
        }
        return body;
    }

    private String callKakaoOcr(byte[] imageBytes) throws Exception {
        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "KakaoAK " + kakaoAppKey);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        ByteArrayResource imageResource = new ByteArrayResource(imageBytes) {
            @Override
            public String getFilename() { return "receipt.jpg"; }
        };
        body.add("image", imageResource);

        HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);
        ResponseEntity<String> response = restTemplate.postForEntity(KAKAO_OCR_URL, requestEntity, String.class);

        KakaoOcrApiResponse ocrResponse = objectMapper.readValue(response.getBody(), KakaoOcrApiResponse.class);

        StringBuilder text = new StringBuilder();
        if (ocrResponse.result() != null) {
            for (KakaoOcrApiResponse.RecognitionResult result : ocrResponse.result()) {
                if (result.recognitionWords() != null) {
                    result.recognitionWords().forEach(w -> text.append(w).append("\n"));
                }
            }
        }
        return text.toString();
    }

    private OcrResult parseReceiptText(String text) {
        BigDecimal totalAmount = extractAmount(text);
        String storeName = extractStoreName(text);
        return new OcrResult(totalAmount, storeName, null, totalAmount != null ? 0.8 : 0.0);
    }

    private BigDecimal extractAmount(String text) {
        BigDecimal maxAmount = null;
        Matcher matcher = AMOUNT_PATTERN.matcher(text);
        while (matcher.find()) {
            String numStr = matcher.group(1).replace(",", "").replace("원", "");
            try {
                BigDecimal amount = new BigDecimal(numStr);
                if (maxAmount == null || amount.compareTo(maxAmount) > 0) {
                    maxAmount = amount;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return maxAmount;
    }

    private String extractStoreName(String text) {
        List<String> lines = List.of(text.split("\n"));
        return lines.stream()
            .map(String::trim)
            .filter(line -> STORE_PATTERN.matcher(line).matches())
            .findFirst()
            .orElse(null);
    }
}
