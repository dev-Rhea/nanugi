# Reliability Hardening Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans; implement sequentially with failing regression tests before each production change.

**Goal:** 사용자 승인 보완 목록의 실제 연결 공백·중복 결제 위험·권한 공백을 해소한다.
**Architecture:** 현재 6개 서비스와 공유 DB/도메인을 유지한다. Kafka DTO 계약을 명시하고 배치 청크의 상태·이벤트를 원자적으로 저장한다. 공개 쓰기는 참가자 capability 토큰, PG는 안정된 주문번호와 customerKey로 보호한다.
**Tech Stack:** Java 21, Spring Boot 4, Kafka, JPA/PostgreSQL, Redis, Spring Batch, RestClient, JUnit/Embedded Kafka/H2.
**Spec:** docs/superpowers/specs/2026-12-08-reliability-hardening.md

## Global Constraints
- 실제 PG/카카오 호출과 실행 환경 DB 변경 없음. 기존 암호화 키/레거시 성공 상태 호환 유지.
- 순차 구현. 각 단계 RED→GREEN, 마지막 전체 test/bootJar 및 독립 리뷰.
- 새 결제 호출마다 주문번호를 바꾸지 않음. 불확실한 승인을 확정 실패로 저장하지 않음.
- 가입 토큰은 랜덤 256bit, DB에는 SHA-256만 저장. 소유권 검증 없는 공개 쓰기 없음.

## Review Focus
- 발행 서비스의 클래스 헤더가 소비자 클래스패스에 없어도 처리 가능한가.
- DB 롤백 후 PG 승인 복구 및 마지막 청크 직후 종료가 안전한가.
- 빈 금액·소수·중복 UUID·다른 참가자 토큰이 거부되는가.
- 비로그인 조회와 제한된 변경 권한이 구분되는가.
- Outbox SUCCESS와 카카오 SENT/FAILED가 구분되는가.

### Task 1: Kafka 계약
Files: order/analysis KafkaConfig, consumers, EmbeddedKafka tests.
- [x] RED: 헤더 없는 결제 결과, 외부 클래스 헤더 분석, 잘못된 메시지 후 정상 메시지.
- [x] StringDeserializer/DTO 파싱·오류 정책 구현, GREEN.

### Task 2: 참가자 결제 상태
Files: ParticipantPaymentWriter, GroupBuyParticipantRepository, batch integration tests.
- [x] RED: 성공·실패 상태 반영과 Outbox 실패 시 함께 롤백.
- [x] 그룹/참가자 매칭, 결제 필드 업데이트, 배송 제출 통합 GREEN.

### Task 3: 결제 재시도
Files: PaymentBatchItem, batch processor, PaymentGateway/Toss, request DTOs, tests.
- [x] RED: 동일 주문 재사용, 승인 결과 복구, customerKey, 일시 장애 PENDING 유지.
- [x] 영속 주문번호·조회·멱등성·오류 분류 구현, GREEN.

### Task 4: 남은 Outbox
Files: 공통/주문 Outbox, OrderEventPublisher, 배치 완료 Outbox, relays, tests.
- [x] RED: 커밋/롤백/브로커 장애/마지막 청크 종료/중복 요청.
- [x] 트랜잭션 선저장·스케줄 복구·중복 이벤트 억제, GREEN.

### Task 5: 금액과 사다리 입력
Files: 금액 DTO/서비스, CalculationService, LadderService, tests.
- [x] RED: 소수·음수·0·중복 UUID·잘못된 순열.
- [x] 양수 정수 원, 유일성 및 순열 검증, GREEN.

### Task 6: 공개 조회·참가자 권한
Files: 주문 SecurityConfig, participant access service/domain/DTO/controller, 공개 사다리 API, tests.
- [x] RED: 비로그인 GET, 잘못된 token/다른 참가자, 권한 있는 변경.
- [x] 제한적 공개 경로·해시 capability·사다리 응답, GREEN.

### Task 7: 빌링키 등록
Files: 내부 발급 API, PG interface/client, 주문 등록 요청/Feign/service, tests.
- [x] RED: 빈 키 거부, 내부 인증, authKey/customerKey 교환, PG 카드 메타데이터 사용.
- [x] 발급 결과만 저장, customerKey 결제 연결, GREEN.

### Task 8: 실제 발송 상태
Files: notification log/repository/service/admin security/controller, tests.
- [x] RED: eventId 상관관계, 토큰 실패·부분 성공·중복 재전달, 관리자 권한.
- [x] 상태 기록/조회 및 DTO, GREEN.

### Task 9: 전체 검증과 문서
- [x] 전체 ./gradlew test bootJar, 별도 리뷰, 지적 수정.
- [x] 변경 API·스키마·실제 보장 범위와 테스트 결과 기록.

## Execution ledger
- Start: b6ccb5a, working tree clean. 현재 checkout 재사용.
- PG API reference: https://docs.tosspayments.com/reference (빌링 customerKey, 주문 조회와 POST 멱등성 지원 확인).

- Task 1 complete: 두 Embedded Kafka 회귀가 기존 설정에서 실패 후 문자열 수신으로 통과 (/tmp/nanugi-hardening-task1-{red,green}.log).
- Task 2 complete: 참가자 상태/금액/영수증과 Outbox를 같은 청크에서 저장. 실제 H2 성공 및 Outbox 실패 롤백 테스트 통과. 기존 reader/writer 독립 테스트는 참가자 저장소만 대역으로 분리.
- Task 3 progress: 주문번호를 엔티티 생성·레거시 staging 시 영속화, 재시작에서 재사용. Toss는 issued customerKey를 받고 사전 주문 조회·POST 멱등성 키, 불확실 결과 예외를 구현. 관련 테스트 통과. customerKey 발급·전달 연결은 Task 7에서 마무리.
- Task 4 design: OrderEventOutbox(공통 도메인/주문 전용 repo·relay)로 결제 요청·분석 완료 발행 선저장. 전건 결제 완료는 기존 PaymentEventOutbox에 마지막 청크와 함께 enqueue(중복 group/type 억제)하고 AFTER_COMMIT+스케줄로 발행. 기존 실패 후 저장 경로는 제거.

- Task 4 complete: 주문 Outbox 커밋/롤백/복구, 마지막 청크 aggregate Outbox와 참가자 상태 원자성 테스트 통과.
- Task 5 complete: 소수/비양수/상한 초과 및 중복 UUID/잘못된 순열 거부. 총액 수정 시 재계산.
- Task 6 complete: 공개 GET/join 및 참가자 capability, 회원 소유권, 공개 사다리 조회, 주문 발행 관리자 API 반영. HTTP 역할 검사 및 실제 변경 서비스 권한 회귀 통과.
- Task 7 complete: authKey/customerKey 내부 발급, PG 카드 메타데이터만 저장, 실제 발급 customerKey 승인 연결, production HTTP 시간 제한. 내부 API 키/빈 요청/Toss HTTP 계약 테스트 통과.
- Task 8 complete: eventId/수신자별 실제 발송 이력·관리자 조회. 토큰 실패, 부분 실패, 중복 재전달, 실제 H2 detached 엔티티 재시도 갱신 테스트 통과.
- Review fixes: 알림 merge 반환 객체 사용(기존 @Version 충돌 재현 후 수정), 분석 이벤트 필수 필드 검사, 원시 결제/환불 ADMIN 제한. 확정/취소 행 잠금과 확정 후 일반 취소 거부, PG 호출 전 상태 검사 추가.
- Restart verification: 120명 중 첫 50명 커밋 후 51번째 실패/재시작 테스트는 기존 구성에서도 통과했다. saveState(false)를 명시해 상태 필터 집합에 이전 offset을 적용하지 않도록 의도를 고정했다. 이 항목을 재현된 기존 결함으로 주장하지 않는다.
- Final: ./gradlew test bootJar 성공, 총 224개(실패/오류/스킵 0), 6개 실행 JAR. 로그 /tmp/nanugi-hardening-final-security-suite.log. git diff --check 통과. 별도 리뷰 재확인에서 추가 중요 지적 없음.
- Delivery: docs/reliability-hardening.md와 docs/migrations/2026-12-08-reliability-hardening.sql. 실제 DB/외부 발송/PG 호출/배포는 하지 않음. 커밋·푸시는 사용자 요청에 따라 진행.
