package com.payment.paymentservice.remittance;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 카카오페이 송금 게이트웨이 (실서비스용 스텁)
 *
 * <p><b>실제 연동 시 필요한 것:</b>
 * <ul>
 *   <li>카카오페이 파트너 계약 및 CID(가맹점 ID) 발급</li>
 *   <li>Admin Key 발급 (카카오 개발자 콘솔)</li>
 *   <li>수신자 카카오 UUID 기반 송금</li>
 * </ul>
 *
 * <p><b>API 흐름:</b>
 * <pre>
 * 1. 송금 준비: POST https://kapi.kakao.com/v1/payment/remit/ready
 *    Request: { cid, partner_order_id, partner_user_id, receiver_uuid, amount }
 *    Response: { tid, next_redirect_app_url, ... }
 *
 * 2. 송금 승인: POST https://kapi.kakao.com/v1/payment/remit/approve
 *    Request: { cid, tid, partner_order_id, partner_user_id }
 *    Response: { tid, amount, payment_method_type, ... }
 * </pre>
 *
 * <p><b>필요한 설정값 (application-production.yml):</b>
 * <pre>
 * kakao:
 *   pay:
 *     admin-key: ${KAKAO_PAY_ADMIN_KEY}
 *     cid: ${KAKAO_PAY_CID}
 * </pre>
 *
 * @see <a href="https://developers.kakao.com/docs/latest/ko/kakaopay/common">카카오페이 개발자 문서</a>
 */
@Slf4j
@Component
@Profile("production")
public class KakaoPayRemittanceGateway implements RemittanceGateway {

    // TODO: 파트너 계약 후 아래 설정값 주입
    // @Value("${kakao.pay.admin-key}") private String adminKey;
    // @Value("${kakao.pay.cid}") private String cid;
    // private final RestClient restClient;

    @Override
    public RemittanceResult remit(RemittanceCommand command) {
        // TODO: 카카오페이 파트너 계약 후 구현
        // Step 1: 송금 준비 (ready)
        // Step 2: 송금 승인 (approve)
        log.warn("KakaoPayRemittanceGateway 미구현 - 파트너 계약 후 구현 필요");
        throw new UnsupportedOperationException(
            "카카오페이 송금 API 연동은 파트너 계약 후 구현 예정입니다. " +
            "개발 환경에서는 MockRemittanceGateway를 사용하세요."
        );
    }
}