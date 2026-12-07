package com.payment.authservice.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.payment.common.domain.Role;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

class JwtProviderTest {

    private static final String SECRET =
        "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1zaG91bGQtYmUtbG9uZy1lbm91Z2g=";

    private final JwtProvider jwtProvider = new JwtProvider(SECRET, 3_600_000L, 604_800_000L);

    @Test
    void 액세스_토큰에_회원_역할을_담는다() {
        String token = jwtProvider.generateAccessToken(7L, Role.ADMIN);

        assertThat(roleClaimOf(token)).isEqualTo("ADMIN");
        assertThat(jwtProvider.getMemberIdFromToken(token)).isEqualTo(7L);
    }

    @Test
    void 역할이_없으면_USER로_담는다() {
        String token = jwtProvider.generateAccessToken(7L, null);

        assertThat(roleClaimOf(token)).isEqualTo("USER");
    }

    private static String roleClaimOf(String token) {
        return Jwts.parser()
            .verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET)))
            .build()
            .parseSignedClaims(token)
            .getPayload()
            .get("role", String.class);
    }
}
