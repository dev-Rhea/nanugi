# 정산 안내문·알림 구현 대조

2026-12-07 최초 대조 기준은 로컬 `feature/payment`의 `eb22941`와 원격 `origin/dev`의 `a4a635d`이다. 이후 사용자 요청으로 현재 코드를 `c51416e`에 보존하고 원격 dev를 통합했다. 아래 최초 대조·검증 이력과 마지막 통합 절을 구분한다.

| 요구사항 | 기존 로컬 | 원격 dev | 이번 변경 |
| --- | --- | --- | --- |
| ① Claude 정산 안내문과 키워드 대조 | 없음. 상품 요약만 존재 | 없음 | 정산 전용 Claude 클라이언트·검증 서비스·생성 API 추가 |
| ② 자동 재생성·직접 입력·생략 | 없음 | 없음 | 최대 3회 생성, 검증 실패 시 원문 미반환, 직접 선택·생략 API 추가 |
| ③ 개인별 금액·계좌·공유 링크·SETNX | 별도 notification-service가 있으나 계좌는 null, 선점 없음 | auth-service에 eventId·계좌·링크·Redis 7일 선점 있음 | 현재 모듈 구조에서 호환 이벤트 연결. 일시 처리 선점과 확정 완료 기록 분리 |
| ④ 발행 재시도·실패 테이블·스케줄·관리자 | RetryTemplate, NotificationOutbox, 60초 스케줄, 관리 API 존재. 관리자 역할 제한 없음 | 같은 발행 재시도 구조와 ADMIN 제한 존재 | 커밋 후 발행, 동일 ID 재발행, 수동 예산 초기화, 행 잠금, ADMIN 인가, payload 비노출 |

## API

정산자 JWT로 호출한다.

- `POST /api/settlements/{id}/summary`: `{ "summary": "검증된 후보", "verified": true, "attempts": 1 }`. 후보만 반환하고 자동 저장하지 않는다. API 오류·빈 응답·금액 불일치 등으로 모두 실패하면 `summary: null`, `verified: false`. 기본 최대 3회.
- `PUT /api/settlements/{id}/summary`, body `{ "summary": "선택하거나 직접 작성한 문구" }`: 안내문을 저장한다. `{ "summary": null }`, 빈 문자열 또는 공백 문자열은 생략한다. 최대 2,000자. 정산 상세 응답의 `notificationSummary`에 포함된다.
- 기존 `POST /api/settlements/{id}/notify`는 선택한 안내문과 정산 참가자별 금액, 계좌, 공유 토큰을 이벤트에 포함한다.
- 기존 `/api/admin/notifications/**` 조회·수동 재시도는 `role=ADMIN`인 서명된 액세스 토큰만 허용한다. 역할 없는 기존 토큰은 USER로 처리한다. 관리자 역할 변경 후에는 로그인/토큰 갱신이 필요하다.

제목·총액·참가자별 이름과 금액 행을 대조한다. 다른 참가자 금액과의 뒤바뀜, 부분 문자열 금액, 불필요한 추가 금액, 빈 응답을 거부한다. 모든 자연어 사실을 검증하는 시스템은 아니다. 수동 입력은 정산자가 작성한 문구로 취급한다. 정산 제목·내역·참가자·배분 금액을 변경하면 저장된 안내문을 비운다.

## 이벤트와 복구

`eventId`, `bank`, `accountNumber`, `summary`를 양쪽 이벤트 DTO에 연결했다. 기존 shareToken/participant amount도 유지한다. 원격 dev의 auth-service 이벤트 형식과 필드가 호환된다. 통합 후 기본 발송자는 notification-service이다. 원격의 auth-service 발송 코드는 보존하되 컨슈머는 `notification.legacy-consumer-enabled=true`일 때만 켜진다. 두 소비자를 동시에 활성화하지 않는다.

1. 정산 접수와 NotificationOutbox 저장을 같은 트랜잭션으로 커밋한다. 참가자는 발행 접수 처리하고 중복 notify에서 새 이벤트를 만들지 않는다. 기존 `messageSent`는 이 발행 접수 의미이며 카카오 수신 완료 의미가 아니다.
2. 커밋 후 별도 트랜잭션에서 RetryTemplate으로 즉시 발행한다. 실패한 Outbox는 PENDING으로 남고 기본 60초 스케줄이 처리한다. 재시도 간격은 기존 지수 백오프(1·2·4·8분…)를 유지한다. 한도 소진 시 FAILED로 남으며 관리 API로 수동 재시도한다.
3. 수동·자동 재시도는 DB 행 잠금으로 직렬화한다. 발행 실패 이후 프로세스 종료에도 커밋된 Outbox로 복구한다. Outbox 재발행에서 eventId는 유지된다. 이전 Outbox에는 `outbox:{id}`, 이전 Kafka 레코드에는 `topic:partition:offset`을 대체 ID로 사용한다.
4. 수신자는 Lua의 `SET ... NX PX`로 60초 처리 선점을 획득한다. BUSY이면 성공 처리하지 않고 재시도한다. 카카오 API가 해당 uuid를 성공 수신자로 확인한 뒤에만 7일 완료 기록으로 바꾼다. 발송 실패 시 소유자 일치 조건으로 선점을 해제한다. 프로세스 종료로 남은 처리 선점은 만료 후 재시도한다.
5. 성공 참가자는 재전달에서 건너뛰고 실패 참가자만 다시 보낸다. 토큰 조회 실패나 카카오 실패를 소비 성공으로 처리하지 않는다. 컨슈머는 예외를 Kafka 오류 처리기로 넘기며 60초 간격으로 재시도한다.

계좌는 사용자 요구에 따라 수신자 메시지에 입금 가능한 형태로 포함한다. 로그와 관리자 목록 응답에 계좌 원문·JWT·API 오류 원문·Outbox payload를 노출하지 않는다. 긴 안내문은 카카오 미리보기에서 줄이고 상세 문구는 공유 응답에서 확인한다. 카카오 설명 길이 처리는 [카카오 기본 템플릿 문서](https://developers.kakao.com/docs/ko/message-template/default)를 참고했다. Claude 연동은 [Messages API](https://platform.claude.com/docs/en/api/http/messages)를 사용한다.

카카오 외부 발송과 Redis 저장을 하나의 원자적 트랜잭션으로 묶을 수는 없다. 카카오 성공 직후 완료 기록 전 장애 등에서는 중복 가능성이 남으며, 완료 기록 TTL(7일) 이후의 재전달도 중복을 보장하지 않는다.

## 설정

- payment-service: `ANTHROPIC_API_KEY`. 선택: `ANTHROPIC_MODEL`, `ANTHROPIC_BASE_URL`. 키 미설정 시 생성 실패 결과를 반환하며 직접 입력·생략은 사용할 수 있다.
- notification-service: `NOTIFICATION_REDIS_HOST`, `NOTIFICATION_REDIS_PORT`(기본 localhost:6379). 기존 DB/Kafka/auth-service/내부 서비스 키 환경변수도 필요하다.
- `notification.processing-lease` 기본 60초. 카카오 HTTP 연결/읽기 제한은 5초/10초로 선점보다 짧게 설정했다.
- 기존 `ddl-auto: update` 설정이 `settlements.notification_summary` 컬럼을 반영한다. 별도 운영 스키마 관리 환경은 해당 문자열(2,000자, nullable) 컬럼을 함께 반영해야 한다.

초기 구현 검증에서는 Claude HTTP 계약을 로컬 서버로, 카카오 호출은 테스트 대역으로, Redis Lua는 별도 redis-server 프로세스로 검증했다. 이후 2026-12-07 IntelliJ PaymentServiceApplication 설정의 키로 실제 Claude API 연동도 검증했다. 카카오 실발송은 하지 않았다. Redis 통합 테스트는 `redis-server`가 PATH에 있어야 하며 `REDIS_SERVER_BINARY`로 경로를 지정할 수 있다.

## 최초 통합 전 검증 이력

- 이번 변경 관련 테스트 26개 통과(요약 6, Claude HTTP 1, Outbox 복구 2, 실제 H2 트랜잭션 2, 관리자 접근 1, JWT 역할 6, 카카오 발송 3, 템플릿 1, 실제 Redis 2, Kafka 컨슈머 2).
- 전체 `./gradlew test --continue -I /tmp/nanugi-test-redis.init.gradle`: 95개 중 93개 통과, 2개 실패. init script는 기존 인증 Redis(6379)를 건드리지 않고 별도 테스트 Redis(16379)를 사용하도록 만든 임시 설정이다. 테스트 전용 Redis는 종료했다.
- 남은 실패는 기존 `ConcurrentPaymentLockTest`의 `동일 orderId로 50개 스레드가 동시 결제 시 PG사 호출은 정확히 1회`, `서로 다른 orderId는 동시에 모두 실행`이다. 기존 `DistributedLockAspect`의 `Required to bind 2 arguments, but only bound 1` 오류가 확인됐다. 원격에는 같은 증상을 고친 `861adaf` 이력이 있으며, 현재 미추적 로컬 분산락 구현에는 적용되지 않았다. 이번 정산 안내·알림 작업과 별개여서 변경하지 않았다.
- auth-service 기존 테스트가 사용하는 embedded-redis 의존성이 빠져 있어 원격과 동일한 테스트 의존성을 복구했다.
- `git diff --check` 통과. 당시에는 기존 사용자 작업을 보존하고 커밋·푸시하지 않았다. 이후 사용자 요청에 따른 통합은 아래 절에 기록한다.

## 실제 Claude 호출 검증 (2026-12-07)

IntelliJ `PaymentServiceApplication`의 환경변수에서 키를 읽어 별도 H2 DB와 임시 HTTP 서버로 검증했다. 키는 출력하거나 테스트 파일에 저장하지 않았다. 기존 실행 서버·DB·카카오 메시지는 건드리지 않았다.

- 정산자 JWT로 `POST /api/settlements/{id}/summary`: HTTP 200, `verified: true`, `attempts: 1`.
- 테스트 총액 30,000원, 테스트영희 20,000원, 테스트민수 10,000원이 Claude 응답과 일치.
- 생성한 안내문 선택 저장: HTTP 200, 응답의 `notificationSummary` 일치.
- `summary: null`로 생략: HTTP 200, 응답의 `notificationSummary`가 null.
- 최초 실호출에서 Claude가 `**총액: 30000원**`처럼 강조 표시를 붙여 올바른 내용이 거부되는 문제를 발견했다. 강조·인라인 코드 표식을 정규화한 뒤 대조하도록 수정했다. 정상 마크다운 응답 허용과 잘못된 참가자 금액 거부 회귀 테스트를 추가했다.
- 정산 요약 서비스 8개 + Claude HTTP 계약 1개 테스트 통과. 별도 실제 API 스모크 테스트 1개도 생성·선택·생략 전 과정을 통과했다.

## 원격 dev 통합

- 기준 원격 커밋: `a4a635d`. 로컬 코드 스냅샷: `c51416e`.
- 빌링키를 결제 요청 이벤트에 싣지 않는 원격 보안 수정, JWT 역할, Embedded Kafka, 공통 분산락 AOP 수정을 반영했다.
- 중복된 로컬 분산락·Redisson·배치 실행 빈은 공통 락과 원격 배치 실행 경로로 통합했다. 단건 주문 락은 처리 중 동시 진입을 차단하며, 처리 완료 후 재요청까지 영구 멱등성을 보장하는 것은 아니다. 동시성 테스트도 이 보장 범위를 명시해 검증한다.
- 배치 결과와 참가자별 `PaymentOutbox`는 같은 청크 트랜잭션으로 저장한다. 참가자 이벤트는 `participant.payment.success/failed`, 공동구매 전건 성공은 기존 `group-buy.payment.success`로 구분한다.
- 상태가 바뀌는 PENDING 집합을 offset 페이지로 읽으면 50명 이후 누락되므로 기존 로컬 커서 Reader를 유지했다. 120명 모두 처리되는 회귀 테스트를 추가했다.
- 배치 항목은 기존 `PAYMENT_ENCRYPTION_KEY` 암호문과 `SUCCESS` 상태를 읽을 수 있게 유지했다. 신규 완료 상태 PAID도 지원하고, 과거 product_name 미저장 행은 nickname으로 표시한다. PAYMENT_ENCRYPTION_KEY 생략 시 BILLING_KEY_SECRET을 사용한다. 기존 저장 키를 임의 변경하지 않는다.
- Docker Compose에 notification-service(8085)를 포함했고 `INTERNAL_SERVICE_KEY`, 선택적인 `ANTHROPIC_API_KEY`를 `.env.example`에 추가했다. 기존 .idea 환경변수와 API 키는 Git에 포함하지 않는다.

기존 PostgreSQL DB의 status CHECK 제약이 `SUCCESS` 또는 `PAID` 한쪽만 허용하는 경우, 배포 전에 두 값을 허용하도록 제약을 반영해야 한다. 자동 ddl-update는 기존 CHECK 제약의 교체를 보장하지 않는다. 이 작업은 코드 통합·푸시이며 실행 중인 DB나 컨테이너를 변경하지 않았다.

### 통합 검증

- `./gradlew test bootJar --continue` 성공. 전체 테스트 188개 통과, 실패·스킵 0개. 6개 서비스 실행 JAR 생성 성공.
- `docker compose config --quiet` 성공. 검증용 환경변수만 사용했으며 컨테이너 실행·재배포는 하지 않았다.
- 원격 dev의 Embedded Kafka 소비자 테스트, 빌링키 이벤트 미포함 검증, 기존 DB 호환 회귀, 120명 배치 처리, 실제 Redis 중복 억제·공통 락 검증을 포함한다.

- 통합 후 IntelliJ 키를 사용한 실제 Claude 스모크 테스트도 성공했다. 생성 HTTP 200, verified=true, attempts=1, 선택·생략 HTTP 200. 임시 H2/HTTP 서버를 사용했으며 카카오 실발송은 하지 않았다.

## 2026-12-08 후속 보완

현재 코드는 [신뢰성 보완 기록](reliability-hardening.md)을 따릅니다. 추가된 NotificationLog의 eventId·수신자별 SENT 기록이 유지되면 Redis TTL 이후에도 재발송을 건너뜁니다. 공동구매 결제 요청과 전건 완료도 트랜잭션 Outbox로 전환했으며 PG 재시도에 고정 주문번호·customerKey·Idempotency-Key를 사용합니다. 위 과거 검증 수치와 한계는 해당 시점 기록입니다.
