package com.payment.paymentservice.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 토큰의 role 클레임을 권한으로 옮기는지 검증한다. 이전에는 모든 요청에 ROLE_USER만
 * 부여해 /api/admin/** 를 역할로 막을 수 없었다.
 */
class JwtAuthenticationFilterTest {

    private static final String SECRET =
        "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1zaG91bGQtYmUtbG9uZy1lbm91Z2g=";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET));

    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(new JwtProvider(SECRET));

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ADMIN_역할_토큰이면_ROLE_ADMIN을_부여한다() throws Exception {
        assertThat(authoritiesFor(token("ADMIN"))).containsExactly("ROLE_ADMIN");
    }

    @Test
    void USER_역할_토큰이면_ROLE_USER를_부여한다() throws Exception {
        assertThat(authoritiesFor(token("USER"))).containsExactly("ROLE_USER");
    }

    @Test
    void 역할_클레임이_없는_이전_토큰은_ROLE_USER로_본다() throws Exception {
        assertThat(authoritiesFor(token(null))).containsExactly("ROLE_USER");
    }

    @Test
    void 알_수_없는_역할은_ROLE_USER로_본다() throws Exception {
        assertThat(authoritiesFor(token("SUPERUSER"))).containsExactly("ROLE_USER");
    }

    private Iterable<String> authoritiesFor(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.getPrincipal()).isEqualTo(7L);
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    private static String token(String role) {
        var builder = Jwts.builder()
            .subject("7")
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + 60_000));
        if (role != null) {
            builder.claim("role", role);
        }
        return builder.signWith(KEY).compact();
    }
}
