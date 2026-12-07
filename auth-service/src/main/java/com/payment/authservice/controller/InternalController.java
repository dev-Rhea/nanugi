package com.payment.authservice.controller;

import com.payment.authservice.dto.MemberTokenResponse;
import com.payment.authservice.repository.MemberRepository;
import com.payment.common.domain.Member;
import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 내부 서비스 간 통신을 위한 엔드포인트.
 * X-Internal-Service-Key 헤더로 인증합니다.
 * 외부에 노출되지 않도록 인프라 수준에서 차단해야 합니다.
 */
@Slf4j
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalController {

    private final MemberRepository memberRepository;

    @Value("${internal.service-key}")
    private String internalServiceKey;

    @GetMapping("/members/{memberId}/kakao-token")
    public ResponseEntity<MemberTokenResponse> getKakaoToken(
        @RequestHeader("X-Internal-Service-Key") String serviceKey,
        @PathVariable Long memberId) {

        if (!internalServiceKey.equals(serviceKey)) {
            log.warn("Invalid internal service key from request for memberId={}", memberId);
            throw new CustomException(CustomErrorCode.UNAUTHORIZED, "유효하지 않은 내부 서비스 키입니다.");
        }

        Member member = memberRepository.findById(memberId)
            .orElseThrow(() -> new CustomException(CustomErrorCode.NOT_FOUND, "회원을 찾을 수 없습니다."));

        return ResponseEntity.ok(new MemberTokenResponse(member.getId(), member.getKakaoAccessToken()));
    }
}
