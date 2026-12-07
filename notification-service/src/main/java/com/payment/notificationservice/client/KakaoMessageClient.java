package com.payment.notificationservice.client;

import com.payment.notificationservice.dto.KakaoMessageResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 카카오 친구에게 메시지 전송 API 클라이언트.
 * 호스트의 카카오 액세스 토큰으로 참가자들에게 정산 알림을 발송합니다.
 */
@FeignClient(name = "kakaoMessageClient", url = "https://kapi.kakao.com")
public interface KakaoMessageClient {

    @PostMapping(
        value = "/v1/api/talk/friends/message/default/send",
        consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE
    )
    KakaoMessageResponse sendToFriends(
        @RequestHeader("Authorization") String authorization,
        @RequestParam("receiver_uuids") String receiverUuids,
        @RequestParam("template_object") String templateObject
    );
}
