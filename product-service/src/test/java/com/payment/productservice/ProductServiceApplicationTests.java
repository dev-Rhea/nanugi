package com.payment.productservice;

import com.payment.productservice.ai.AiSummaryClient;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

@SpringBootTest
@Import(ProductServiceApplicationTests.TestConfig.class)
class ProductServiceApplicationTests {

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        public AiSummaryClient aiSummaryClient() {
            return Mockito.mock(AiSummaryClient.class);
        }
    }

    @Test
    void contextLoads() {
    }
}
