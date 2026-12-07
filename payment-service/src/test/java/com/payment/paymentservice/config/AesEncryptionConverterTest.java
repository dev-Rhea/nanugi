package com.payment.paymentservice.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AES-256-CBC JPA AttributeConverter 단위 테스트.
 * Spring Context 없이 순수 암호화 로직만 검증합니다.
 *
 * 검증 포인트:
 *  1. 암호화 → 복호화 라운드트립 (원문 복원)
 *  2. 암호문이 평문과 다름 (실제 암호화됨)
 *  3. 동일 원문 → 매번 다른 암호문 (랜덤 IV)
 *  4. null 투명 처리
 *  5. 잘못된 키 길이 → IllegalArgumentException
 */
class AesEncryptionConverterTest {

    // 테스트용 32바이트 Base64 키 (all-zero)
    private static final String TEST_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private AesEncryptionConverter converter;

    @BeforeEach
    void setUp() {
        converter = new AesEncryptionConverter(TEST_KEY);
    }

    @Test
    @DisplayName("암호화 후 복호화하면 원문이 복원된다")
    void encryptThenDecrypt_restoresOriginal() {
        String plainText = "billing-key-abc123";

        String cipherText = converter.convertToDatabaseColumn(plainText);
        String restored = converter.convertToEntityAttribute(cipherText);

        assertThat(restored).isEqualTo(plainText);
    }

    @Test
    @DisplayName("암호문은 원문과 달라야 한다 (실제 암호화 확인)")
    void cipherText_isDifferentFromPlainText() {
        String plainText = "billing-key-abc123";

        String cipherText = converter.convertToDatabaseColumn(plainText);

        assertThat(cipherText).isNotEqualTo(plainText);
        assertThat(cipherText).isNotBlank();
        // Base64 인코딩된 형식인지 확인
        assertThatCode(() -> Base64.getDecoder().decode(cipherText))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("동일 원문을 두 번 암호화하면 서로 다른 암호문이 생성된다 (랜덤 IV)")
    void sameInput_producesDifferentCipherTexts_dueToRandomIv() {
        String plainText = "billing-key-abc123";

        String cipher1 = converter.convertToDatabaseColumn(plainText);
        String cipher2 = converter.convertToDatabaseColumn(plainText);

        assertThat(cipher1).isNotEqualTo(cipher2);
        // 두 암호문 모두 복호화하면 동일한 원문
        assertThat(converter.convertToEntityAttribute(cipher1)).isEqualTo(plainText);
        assertThat(converter.convertToEntityAttribute(cipher2)).isEqualTo(plainText);
    }

    @Test
    @DisplayName("null 입력 시 null 반환 (투명 처리)")
    void nullInput_returnsNull() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }

    @Test
    @DisplayName("빈 문자열도 정상 암호화·복호화된다")
    void emptyString_encryptAndDecrypt() {
        String plainText = "";

        String cipherText = converter.convertToDatabaseColumn(plainText);
        String restored = converter.convertToEntityAttribute(cipherText);

        assertThat(restored).isEqualTo(plainText);
    }

    @Test
    @DisplayName("32바이트가 아닌 키는 IllegalArgumentException을 던진다")
    void invalidKeyLength_throwsException() {
        // 16바이트 키 (128bit — AES-256에 부적합)
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThatThrownBy(() -> new AesEncryptionConverter(shortKey))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("32바이트");
    }

    @Test
    @DisplayName("한국어 등 멀티바이트 문자도 라운드트립 복원된다")
    void multibyte_korean_roundTrip() {
        String plainText = "카카오페이_빌링키_한국어테스트_12345";

        String cipherText = converter.convertToDatabaseColumn(plainText);
        String restored = converter.convertToEntityAttribute(cipherText);

        assertThat(restored).isEqualTo(plainText);
    }
}
