package com.payment.authservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * 리프레시 토큰은 Redis에 키가 있는지뿐 아니라, 저장된 회원 ID가 토큰의 주인과
 * 같은지까지 확인한다.
 */
@ExtendWith(MockitoExtension.class)
class TokenServiceTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        tokenService = new TokenService(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void 저장된_회원과_토큰_주인이_같으면_유효하다() {
        when(valueOperations.get("refresh_token:rt")).thenReturn("7");

        assertThat(tokenService.isRefreshTokenOwnedBy("rt", 7L)).isTrue();
    }

    @Test
    void 저장된_회원이_다르면_유효하지_않다() {
        when(valueOperations.get("refresh_token:rt")).thenReturn("8");

        assertThat(tokenService.isRefreshTokenOwnedBy("rt", 7L)).isFalse();
    }

    @Test
    void 저장되지_않은_토큰은_유효하지_않다() {
        when(valueOperations.get("refresh_token:rt")).thenReturn(null);

        assertThat(tokenService.isRefreshTokenOwnedBy("rt", 7L)).isFalse();
    }
}
