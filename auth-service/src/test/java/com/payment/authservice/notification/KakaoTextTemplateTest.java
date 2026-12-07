package com.payment.authservice.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class KakaoTextTemplateTest {

    private KakaoTextTemplate template;

    @BeforeEach
    void setUp() {
        template = new KakaoTextTemplate(new ObjectMapper());
        ReflectionTestUtils.setField(template, "baseUrl", "https://nanugi.test/");
    }

    @Test
    void 공유_토큰이_있으면_정산_페이지_링크를_만든다() {
        assertThat(template.settlementUrl("abc-123")).isEqualTo("https://nanugi.test/settlement/abc-123");
    }

    @Test
    void 공유_토큰이_없으면_서비스_첫_화면으로_보낸다() {
        assertThat(template.settlementUrl(null)).isEqualTo("https://nanugi.test");
        assertThat(template.settlementUrl(" ")).isEqualTo("https://nanugi.test");
    }

    @Test
    void 토큰에_경로_문자가_섞여도_경로를_벗어나지_않게_인코딩한다() {
        assertThat(template.settlementUrl("a/../b c")).isEqualTo("https://nanugi.test/settlement/a%2F..%2Fb%20c");
    }

    @Test
    void 링크를_지정하면_web_url과_mobile_web_url에_넣는다() {
        String json = template.build("hi", "https://nanugi.test/settlement/t");

        assertThat(json)
            .contains("\"web_url\":\"https://nanugi.test/settlement/t\"")
            .contains("\"mobile_web_url\":\"https://nanugi.test/settlement/t\"");
    }
}
