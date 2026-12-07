package com.payment.notificationservice.client;

import com.payment.notificationservice.dto.MemberTokenResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * auth-service 내부 API 클라이언트.
 * 알림 발송을 위해 호스트의 카카오 액세스 토큰을 조회합니다.
 * 내부 서비스 키로 인증됩니다.
 */
@FeignClient(name = "authServiceClient", url = "${auth-service.url}")
public interface AuthServiceClient {

    @GetMapping("/internal/members/{memberId}/kakao-token")
    MemberTokenResponse getKakaoToken(
        @RequestHeader("X-Internal-Service-Key") String serviceKey,
        @PathVariable Long memberId
    );
}
