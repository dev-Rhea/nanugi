# 2026-12-08 순차 보완

기준 커밋: `b6ccb5a`, `feature/payment` 브랜치에 적용. 실제 PG 승인·카카오 발송·실행 DB 변경 없이 테스트했다.

## 반영 내용

| 구간 | 변경 및 보장 범위 |
|---|---|
| Kafka 계약 | 주문 결제 결과와 분석 이벤트를 문자열로 받아 로컬 DTO로 변환한다. 발행자 클래스 헤더에 의존하지 않으며 JSON 오류·필수 필드 누락은 건너뛴다. 다른 처리 실패는 재시도한다. |
| 배치 결제 | 청크에서 참가자의 PAID/실패 상태, 금액·결제키·영수증과 PaymentBatchItem, 참가자 PaymentOutbox를 함께 저장한다. 이미 PAID/REFUNDED인 참가자를 되돌리지 않는다. |
| PG 재시도 | 호출 전에 주문번호를 영속화하고 재시작에도 유지한다. Toss는 주문 조회 후 승인하고 같은 Idempotency-Key와 발급 당시 customerKey를 사용한다. 서버·통신 오류와 결과 불명은 예외로 청크를 롤백해 PENDING을 유지한다. |
| 주문 발행 | 모집 확정·분석 완료/취소와 OrderEventOutbox를 함께 저장한다. 커밋 후 발행하고 5초마다 준비된 최대 100건을 재조회한다. 실패 간격은 1·2·4·8분, 5회 실패 시 FAILED다. |
| 전건 완료 | 마지막 결제 청크에서 전원 성공 여부를 확인하고 PaymentEventOutbox를 함께 저장한다. 커밋 후 발행하며 기존 60초 재시도 스케줄로 복구한다. 그룹·이벤트 유형별 유일성을 둔다. |
| 금액·사다리 | 양수 정수 원(최대 9,999,999,999,999), 중복/빈 참가자 식별자, 잘못된 사다리 순열·나머지를 거부한다. 금액 변경 시 참가자 금액도 재계산한다. |
| 비회원 권한 | 공개 조회·가입을 열고 이탈·빌링 등록·배송지 수정은 회원 소유권 또는 참가자별 토큰으로 보호한다. 256bit 토큰 원문은 가입 응답에서만 반환하고 DB에는 SHA-256을 저장한다. |
| 실제 알림 상태 | NotificationLog를 eventId·수신자별로 갱신한다. 호스트 토큰 조회 실패와 카카오 실패를 기록하고 재시도 성공 시 같은 행을 SENT로 바꾼다. DB SENT와 Redis SENT를 확인해 중복을 억제한다. |

## 클라이언트 변경

주문 서비스는 기본 포트 8082, 결제 서비스는 8081, 알림 서비스는 8085다.

1. `POST /api/group-buys/public/{shareToken}/join`에 `kakaoUuid`, `nickname`을 보낸다. 응답의 `participantAccessToken`을 참가자별로 보관한다. 해당 응답에는 `Cache-Control: no-store`를 붙인다.
2. 비회원 이탈(DELETE `.../leave`), 빌링 등록(POST `.../billing-key`), 배송 정보(POST `.../shipping-info`)에는 기존 `kakaoUuid` 쿼리와 `X-Participant-Token` 헤더를 보낸다. 로그인한 실제 참가자는 본인 JWT로도 변경할 수 있다. 공유 토큰·UUID만으로는 변경할 수 없다.
3. 빌링 등록 본문은 `{ "authKey": "발급 인증 결과", "customerKey": "인증에 사용한 고객 식별자" }`다. customerKey는 22~255자다. 클라이언트가 제출한 billingKey·카드 회사·카드 번호는 저장하지 않는다. 주문 서비스가 결제 서비스에 발급을 요청하고 PG 응답의 키·고객 식별자·마스킹 카드 정보만 저장한다.
4. 단건 결제 `/api/payments/process`에는 발급 때의 `customerKey` 필드가 추가됐다. production Toss에서 이 값이 없으면 `CUSTOMER_KEY_REQUIRED`를 반환하며 승인하지 않는다. 기본 Mock 프로필은 실제 PG 발급·승인을 하지 않는다.
5. 공개 사다리 결과: `GET /api/public/settlements/{shareToken}/ladder`. 저장된 seed·순서·나머지 결과를 반환하며 새 게임을 실행하지 않는다. 미실행/잘못된 공유 토큰은 404다.

내부 발급 API는 `POST /internal/billing-keys/issue`이며 `X-Internal-Service-Key`가 일치해야 한다. auth/order/payment/notification에 같은 `INTERNAL_SERVICE_KEY`를 설정한다. 설정이 비어 있으면 발급을 거부한다. notification-service 관리자 API를 사용하려면 다른 서비스와 같은 `JWT_SECRET`도 설정한다. Compose에 전달 설정을 반영했다. 내부 API는 외부에 프록시하지 않고 서비스 간 통신으로만 사용한다.

Toss production HTTP 연결 제한은 3초, 읽기는 10초다. 참가자·단건 결제 락 리스는 60초이며 PG 주문 조회·POST 멱등성도 함께 사용한다. [Toss API 레퍼런스](https://docs.tosspayments.com/reference), [자동결제 인증·빌링키 발급 흐름](https://docs.tosspayments.com/guides/v2/billing/integration)을 기준으로 구현했다.

모집 확정 이후에는 결제가 이미 접수되므로 일반 취소 API를 거부한다(400). 취소·확정은 같은 공동구매 행 잠금으로 직렬화한다. 결제 실행 직전에도 CONFIRMED 상태를 확인해 과거 취소 건의 지연 이벤트가 새 승인을 요청하지 않도록 했다. 확정 이후에는 운영자가 PG 결과를 확인하고 환불 절차를 진행한다.

## 운영 조회

`/api/payments/process`, `/api/payments/batch`, `/api/payments/refund`는 원시 결제 작업이므로 ADMIN으로 제한했다. 일반 회원의 공동구매 결제는 주문 확정→Kafka 경로를 사용한다. 일반 회원에게 단건 결제를 제공하려면 주문 소유권 모델을 추가해야 한다.

아래 조회·재시도 API도 모두 ADMIN 역할 JWT가 필요하며 메시지 원문·계좌·빌링키·참가자 토큰은 반환하지 않는다.

| 서비스 | API | 의미 |
|---|---|---|
| order | GET `/api/admin/order-events?page=0` | 발행 상태, 시도 횟수, 다음 재시도 시각(페이지당 100건) |
| order | POST `/api/admin/order-events/{id}/retry` | 미완료 발행의 예산 초기화 후 재발행. 없는 ID는 404, SUCCESS는 400 |
| payment | 기존 `/api/admin/notifications/outbox/**` | Kafka 정산 알림 발행 상태 및 수동 재시도 |
| notification | GET `/api/admin/notifications/delivery/settlement/{id}` | 정산별 실제 발송 상태 |
| notification | GET `/api/admin/notifications/delivery/event/{eventId}` | 발행 이벤트별 수신자 발송 상태·시도 횟수·오류 분류 |

Outbox SUCCESS는 브로커 발행 완료이며 카카오 SENT를 뜻하지 않는다. Redis 장애 시에는 발송을 보류하고 Kafka에서 재시도한다. 발송 성공은 카카오 API의 수신자 성공 응답 기준이며, 사용자가 메시지를 읽었다는 뜻은 아니다.

## 기존 DB 적용

[수동 SQL](migrations/2026-12-08-reliability-hardening.sql)은 저장만 했으며 실행하지 않았다. Flyway 자동 실행 설정도 추가하지 않았다. 운영 전 아래 점검이 필요하다.

- 쓰기를 중지하고 백업한다. `payment_event_outbox`의 `(group_buy_id,event_type)`, `payment_batch_items.order_id`가 중복인지 확인한 뒤 unique index를 적용한다. 중복은 자동 삭제하지 않는다. 기존 notification_logs의 event_id는 NULL로 유지하고 version만 0으로 채운다.
- 과거 PENDING 중 주문번호가 없는 항목은 PG 승인 이력을 먼저 대조한다. 이미 승인된 주문이라면 원래 주문번호와 결과를 복구해야 한다. 과거 코드에서 승인 직후 DB 기록 전에 종료된 건은 새 주문번호를 생성해 재승인하면 안 된다. 미승인이 확인된 항목만 staging에서 주문번호를 채운다.
- 기존 billingCustomerKey가 없는 빌링키는 주문번호로 customerKey를 추측하지 않는다. PG 발급 당시 값을 확인해 채우거나, 운영자가 기존 예약·작업 항목을 정리하고 다시 인증·등록해야 한다. 배포 전에 해당 건을 분리하고 자동 결제를 재개한다.
- 기존 회원 참가자는 로그인으로 변경할 수 있다. 기존 비회원은 새 토큰이 없으므로 공유 UUID만으로 권한을 복구하지 않는다. 운영자가 예약/결제 상태를 확인한 뒤 재참여를 안내한다.
- 기존 `BILLING_KEY_SECRET`, `PAYMENT_ENCRYPTION_KEY`는 바꾸지 않는다. 신규 암호화 방식으로 데이터를 임의 재저장하지 않았다. 기존 SUCCESS 상태도 읽는다.

## 남는 한계

- Outbox 전송은 at-least-once다. Kafka 성공 직후 DB 커밋 전에 종료되면 이벤트가 재전달될 수 있어 소비자 멱등 처리가 필요하다.
- 카카오 API 호출과 Redis/DB 기록은 원자적이지 않다. 카카오 성공 직후 두 기록 전에 종료되면 중복 발송 가능성이 남는다. DB SENT가 보존된 이벤트는 Redis 7일 TTL 이후에도 건너뛰지만, 기록 삭제·과거 eventId 없는 로그까지 영구 보장하지는 않는다.
- 배송 시작·배송지 입력 완료·배송 완료 알림은 이번 Outbox 대상에 포함하지 않았다. PG 환불의 원격 멱등성도 이번 범위에 포함하지 않는다.
- 불확실 결제의 PENDING 보존은 승인 결과가 확정 실패라는 뜻이 아니다. Kafka 처리 재시도 예산을 소진한 배치에는 자동 무한 재실행을 추가하지 않았다. 운영자가 PG 상태와 배치 상태를 확인한 뒤 기존 배치 API를 같은 그룹 ID로 재실행해야 한다.
- 실제 PG·카카오 자격증명과 프론트엔드의 새 요청 형식 연결은 배포 환경에서 별도 확인한다. 이번 검증은 HTTP 대역, 실제 H2 트랜잭션, Embedded Kafka, 테스트용 Redis 기준이다.

## 검증 기록

최종 `./gradlew test bootJar` 성공. 전체 224개 테스트 통과, 실패·오류·스킵 0개이며 6개 서비스 실행 JAR을 확인했다. 결과 XML 기준: common 31, auth 24, payment 123, order 16, product 5, analysis 13, notification 12. 마지막 전체 로그는 `/tmp/nanugi-hardening-final-security-suite.log`다. 변경 없는 모듈은 앞선 전체 실행의 최신 성공 결과를 Gradle이 재사용했다. `git diff --check`도 통과했다.

독립 코드 리뷰에서 발견한 알림 JPA 버전 충돌, 분석 메시지 필수 필드 누락, 승인 복구의 원시 API 권한 공백을 수정하고 회귀 테스트로 확인했다. 취소된 공동구매의 지연 결제도 거부한다. 회귀에는 헤더 없는 Kafka 메시지, 잘못된 메시지 건너뛰기, 120명 청크 처리·커밋 이후 재시작, 마지막 청크 Outbox 실패 롤백, PG 기존 승인 조회/불확실 결과, 참가자 토큰·내부 API 키·관리자 역할, 실제 DB 알림 재시도 상태 갱신을 포함한다.
