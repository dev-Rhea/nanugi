package com.payment.authservice.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 카카오 친구 메시지 API의 text 템플릿(template_object)과 메시지에 붙일 링크를 만든다. */
@Component
@RequiredArgsConstructor
public class KakaoTextTemplate {

    private static final String DEFAULT_BASE_URL = "https://nanugi.com";

    private final ObjectMapper objectMapper;

    @Value("${app.base-url:" + DEFAULT_BASE_URL + "}")
    private String baseUrl = DEFAULT_BASE_URL;

    /** 서비스 첫 화면으로 연결되는 메시지. */
    public String build(String text) {
        return build(text, baseUrl());
    }

    public String build(String text, String linkUrl) {
        Map<String, Object> template = Map.of(
            "object_type", "text",
            "text", text,
            "link", Map.of("web_url", linkUrl, "mobile_web_url", linkUrl)
        );
        try {
            return objectMapper.writeValueAsString(template);
        } catch (JsonProcessingException e) {
            throw new CustomException(CustomErrorCode.INTERNAL_SERVER_ERROR, "메시지 생성에 실패했습니다.");
        }
    }

    /**
     * 정산 공유 페이지 링크. 공동구매 공유 링크({base-url}/group-buy/{shareToken})와 같은 규칙을 따른다.
     * 공유 토큰이 없으면(토큰 도입 전에 쌓인 이벤트 등) 서비스 첫 화면으로 보낸다.
     */
    public String settlementUrl(String shareToken) {
        if (!StringUtils.hasText(shareToken)) {
            return baseUrl();
        }
        String encoded = URLEncoder.encode(shareToken.trim(), StandardCharsets.UTF_8).replace("+", "%20");
        return baseUrl() + "/settlement/" + encoded;
    }

    private String baseUrl() {
        String url = StringUtils.hasText(baseUrl) ? baseUrl.trim() : DEFAULT_BASE_URL;
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
