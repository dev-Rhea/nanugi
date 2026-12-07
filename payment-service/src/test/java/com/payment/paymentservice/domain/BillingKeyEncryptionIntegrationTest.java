package com.payment.paymentservice.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.payment.paymentservice.config.TestConfig;
import com.payment.paymentservice.repository.PaymentBatchItemRepository;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * billingKey AES-256 DB 저장 검증 통합 테스트.
 *
 * JPA로 저장된 billingKey가 DB에는 암호문으로, 애플리케이션에서는 평문으로 보이는지
 * JdbcTemplate으로 raw SQL을 조회하여 직접 검증합니다.
 *
 * 검증 포인트:
 *  1. DB raw 컬럼값이 평문과 다름 (암호화됨)
 *  2. DB raw 컬럼값이 Base64 형식 (AES-CBC 암호문)
 *  3. JPA 조회 시 복호화된 평문이 원본과 일치
 *  4. 동일 billingKey를 가진 두 레코드의 암호문이 서로 다름 (IV 랜덤성 DB 레벨 확인)
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestConfig.class)
@org.springframework.test.context.TestPropertySource(properties =
    "billing-key.encryption-secret=rvILiS98aExod2KzvYzvRDgQ64pXia3QafMyMCwkmoQ=")
class BillingKeyEncryptionIntegrationTest {

    @Autowired
    private PaymentBatchItemRepository batchItemRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Value("${payment.encryption.key}")
    private String paymentEncryptionKey;

    @Test
    void readsExistingCiphertextWithTheOriginalPaymentEncryptionKey() {
        var item = batchItemRepository.save(batchItem(91L, 1L, "placeholder"));
        String original = "BILLING_KEY_BEFORE_MERGE";
        String ciphertext = new com.payment.paymentservice.config.AesEncryptionConverter(paymentEncryptionKey)
            .convertToDatabaseColumn(original);
        jdbcTemplate.update("UPDATE payment_batch_items SET billing_key = ? WHERE id = ?", ciphertext, item.getId());
        assertThat(batchItemRepository.findById(item.getId()).orElseThrow().getBillingKey()).isEqualTo(original);
    }

    @Test
    void readsLegacySuccessfulRowsWithoutProductName() {
        var item = batchItemRepository.save(batchItem(92L, 1L, "billing-key"));
        jdbcTemplate.update("UPDATE payment_batch_items SET status = 'SUCCESS', product_name = NULL WHERE id = ?", item.getId());
        var loaded = batchItemRepository.findById(item.getId()).orElseThrow();
        assertThat(loaded.getStatus().name()).isEqualTo("SUCCESS");
        assertThat(loaded.getProductName()).isEqualTo(loaded.getNickname());
    }

    @BeforeEach
    void setUp() {
        batchItemRepository.deleteAll();
    }

    @Test
    @DisplayName("DB에 저장된 billing_key 컬럼값은 평문이 아닌 암호문이다")
    void billingKey_storedAsEncryptedNotPlaintext() {
        String plainBillingKey = "MY_BILLING_KEY_SECRET_12345";
        PaymentBatchItem item = batchItem(1L, 1L, plainBillingKey);
        batchItemRepository.save(item);

        // JdbcTemplate으로 raw 컬럼값 직접 조회
        String rawValue = jdbcTemplate.queryForObject(
            "SELECT billing_key FROM payment_batch_items WHERE group_buy_id = 1",
            String.class
        );

        assertThat(rawValue)
            .as("DB raw 컬럼은 평문이 아니어야 합니다")
            .isNotEqualTo(plainBillingKey);
        assertThat(rawValue)
            .as("DB raw 컬럼은 비어있지 않아야 합니다")
            .isNotBlank();
    }

    @Test
    @DisplayName("DB raw 컬럼값은 Base64 인코딩된 형식이다 (AES-CBC 암호문)")
    void billingKey_rawValueIsBase64Encoded() {
        PaymentBatchItem item = batchItem(2L, 1L, "BILLING_KEY_FOR_BASE64_TEST");
        batchItemRepository.save(item);

        String rawValue = jdbcTemplate.queryForObject(
            "SELECT billing_key FROM payment_batch_items WHERE group_buy_id = 2",
            String.class
        );

        // Base64 디코딩이 가능한지 확인
        assertThatCode(() -> java.util.Base64.getDecoder().decode(rawValue))
            .as("DB raw 값이 유효한 Base64 형식이어야 합니다")
            .doesNotThrowAnyException();

        // IV(16바이트) + 최소 암호문 길이 확인: Base64(16+16) = 44자 이상
        byte[] decoded = java.util.Base64.getDecoder().decode(rawValue);
        assertThat(decoded.length)
            .as("복호화된 바이트는 IV(16) + 암호문 이상이어야 합니다")
            .isGreaterThanOrEqualTo(32);
    }

    @Test
    @DisplayName("JPA로 조회하면 암호화 전 원본 billingKey가 복호화되어 반환된다")
    void billingKey_jpaLoadDecryptsCorrectly() {
        String originalKey = "ORIGINAL_BILLING_KEY_TO_DECRYPT";
        PaymentBatchItem saved = batchItemRepository.save(batchItem(3L, 1L, originalKey));

        PaymentBatchItem loaded = batchItemRepository.findById(saved.getId()).orElseThrow();

        assertThat(loaded.getBillingKey())
            .as("JPA로 조회한 billingKey는 복호화된 원본이어야 합니다")
            .isEqualTo(originalKey);
    }

    @Test
    @DisplayName("동일한 billingKey를 가진 두 레코드의 DB 암호문은 서로 다르다 (랜덤 IV)")
    void sameBillingKey_differentCipherTextsInDb() {
        String sameBillingKey = "SAME_BILLING_KEY_FOR_IV_TEST";

        batchItemRepository.save(batchItem(4L, 1L, sameBillingKey));
        batchItemRepository.save(batchItem(4L, 2L, sameBillingKey));

        String cipher1 = jdbcTemplate.queryForObject(
            "SELECT billing_key FROM payment_batch_items WHERE group_buy_id = 4 AND participant_id = 1",
            String.class
        );
        String cipher2 = jdbcTemplate.queryForObject(
            "SELECT billing_key FROM payment_batch_items WHERE group_buy_id = 4 AND participant_id = 2",
            String.class
        );

        assertThat(cipher1)
            .as("동일 평문이라도 IV가 달라 암호문이 달라야 합니다")
            .isNotEqualTo(cipher2);

        // 두 암호문 모두 JPA로 조회하면 동일 원문
        assertThat(batchItemRepository.findAll())
            .extracting(PaymentBatchItem::getBillingKey)
            .containsOnly(sameBillingKey);
    }

    @Test
    @DisplayName("billingKey가 변경되면 DB 암호문도 변경된다")
    void billingKey_updateProducesDifferentCipherText() {
        PaymentBatchItem item = batchItem(5L, 1L, "INITIAL_KEY");
        PaymentBatchItem saved = batchItemRepository.save(item);

        String cipherBefore = jdbcTemplate.queryForObject(
            "SELECT billing_key FROM payment_batch_items WHERE id = " + saved.getId(),
            String.class
        );

        // 항목 삭제 후 다른 billingKey로 재저장 (동일 위치)
        batchItemRepository.deleteAll();
        batchItemRepository.save(batchItem(5L, 1L, "UPDATED_KEY"));

        String cipherAfter = jdbcTemplate.queryForObject(
            "SELECT billing_key FROM payment_batch_items WHERE group_buy_id = 5",
            String.class
        );

        assertThat(cipherBefore).isNotEqualTo(cipherAfter);
        assertThat(batchItemRepository.findByGroupBuyId(5L).get(0).getBillingKey())
            .isEqualTo("UPDATED_KEY");
    }

    // ─── helpers ──────────────────────────────────────────────────────────

    private PaymentBatchItem batchItem(Long groupBuyId, Long participantId, String billingKey) {
        return PaymentBatchItem.builder()
            .groupBuyId(groupBuyId)
            .participantId(participantId)
            .nickname("테스트유저_" + participantId)
            .billingKey(billingKey)
            .amount(BigDecimal.valueOf(50000))
            .build();
    }
}
