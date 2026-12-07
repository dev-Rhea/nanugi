package com.payment.notificationservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;

class NotificationTemplateServiceTest {
    @Test void preservesParticipantAmountAndAccountWhenOptionalSummaryIsLong() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var templates = new NotificationTemplateService(mapper);
        ReflectionTestUtils.setField(templates, "appBaseUrl", "https://nanugi.example");
        var content = mapper.readTree(templates.buildSettlementRequestTemplate("정산자", new BigDecimal("15000.50"),
            "SHINHAN", "123-456-789", "shared", "안내문".repeat(500))).path("content");
        assertThat(content.path("description").asText()).startsWith("금액: 15,000.5원\n계좌: 신한은행 123-456-789");
        assertThat(content.path("description").asText()).hasSizeLessThanOrEqualTo(200);
        assertThat(content.path("link").path("web_url").asText()).isEqualTo("https://nanugi.example/settlement/shared");
    }
}
