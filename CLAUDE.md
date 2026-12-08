# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Nanugi는 공동 구매와 소셜 정산을 돕는 MSA 기반 결제·정산 플랫폼입니다.
정산 금액을 1/N로 나누고, 사다리 타기로 부담자를 정합니다.
공동 구매에서는 '노쇼'를 막기 위해 빌링키로 결제를 예약해 두었다가 확정 시 일괄 승인합니다.

## Build Commands

```bash
# Build all modules
./gradlew build

# Build specific module
./gradlew :auth-service:build
./gradlew :common:build

# Run tests
./gradlew test

# Run single test class
./gradlew :auth-service:test --tests "com.payment.authservice.AuthServiceApplicationTests"

# Run auth-service application
./gradlew :auth-service:bootRun

# Clean build
./gradlew clean build
```

로컬 통합 실행은 루트의 `docker-compose.yml`을 사용합니다.

## 기술 스택
- Backend: Java 21, Spring Boot 4.0.1, Spring Cloud 2025.1.0 (OpenFeign)
- Database: PostgreSQL, Redis (Redisson 분산락)
- Messaging: Apache Kafka
- Batch: Spring Batch (payment-service 일괄 결제)
- Security: Spring Security, JWT (jjwt), Kakao OAuth2 (auth-service)
- External API: 카카오 API, 스마트택배 배송 조회
- Testing: JUnit 5, Mockito, Testcontainers(일부), H2 테스트 프로필

## Module Structure
- `:common`: 공유 도메인 엔티티(Member, GroupBuy, Settlement, Outbox 등), 분산락 AOP(`@DistributedLock`), 빌링키 암호화 컨버터, 공통 예외 처리
- `:auth-service`: 카카오 OAuth2 로그인과 JWT(Access/Refresh) 발급
- `:payment-service`: 정산·사다리 타기, 결제 실행(기본 `MockPaymentGateway`, production `TossPaymentGateway`), 빌링키, Spring Batch 일괄 결제, 결제·알림 이벤트 발행과 재시도
- `:order-service`: 공동 구매 참여, 배송 정보·배송 조회
- `:product-service`: 외부 상품 링크 크롤링(Python 스크립트 호출)과 상품 AI 요약
- `:analysis-service`: 정산·공동 구매·지출 분석 API

- `:notification-service`: 정산 요청·재촉 토픽 소비, 참가자별 카카오 친구 메시지 발송, Redis 중복 억제(포트 8085).

정산 알림 발행과 재시도는 payment-service가 담당합니다. notification-service는 내부 서비스 키로 auth-service에서 방장의 카카오 토큰을 조회합니다. 이전 auth-service 알림 컨슈머는 `notification.legacy-consumer-enabled=true`일 때만 동작하며, notification-service와 동시에 활성화하지 않습니다.

## 이벤트 흐름
- 공동구매 결제: order-service 확정(커밋 후 발행) → `group-buy.payment.request` → payment-service `GroupBuyPaymentRequestConsumer`가 일괄 결제 → 전건 성공 시 `group-buy.payment.success` → order-service가 PAID 전이. 이벤트에는 빌링키를 싣지 않고, payment-service가 participantId로 DB에서 읽습니다. 결제 요청은 주문 트랜잭션의 OrderEventOutbox에 선저장하며, 전건 성공은 마지막 배치 청크의 PaymentEventOutbox에 선저장합니다.
- 카카오 알림 중복 방지: `(eventId, uuid)`별 Redis NX 처리 선점(60초)을 획득하고, 발송 성공 후 완료 기록(7일)으로 전환합니다. Redis 장애 또는 다른 처리자의 선점 중에는 발송을 보류하고 Kafka에서 재시도합니다.
- 카카오 알림 링크: `{app.base-url}/settlement/{shareToken}` (공동구매의 `/group-buy/{shareToken}`과 같은 규칙). 프론트엔드 라우트가 이 경로와 맞아야 합니다.
- 정산 알림: payment-service → `settlement.notification` / `settlement.reminder` → notification-service 컨슈머가 참가자별 카카오 메시지 발송
- 컨슈머는 문자열로 받아 리스너에서 역직렬화합니다. 해석할 수 없는 메시지는 `InvalidEventPayloadException`으로 재시도 없이 넘기고, 그 밖의 실패는 재시도합니다.

## Key Rules
1. **금액 타입**: 금액은 `Long`(원 단위) 또는 `BigDecimal`만 사용합니다. `float`/`double`은 금액에 쓰지 않습니다. 평균 인원 같은 통계 값에만 허용합니다.
2. **이벤트 발행**: 정산 알림은 접수와 `NotificationOutbox`를 같은 트랜잭션으로 저장하고 커밋 후 발행합니다. 실패 건은 지수 백오프로 재시도합니다. 참가자별 결제 결과는 배치 청크에서 `PaymentOutbox`에 함께 저장하며 `participant.payment.success/failed`로 발행합니다. 전건 성공 이벤트(`group-buy.payment.success`)는 별도로 발행해 일부 참가자 성공만으로 주문이 PAID가 되지 않게 합니다. 전건 성공 발행 실패는 기존 `PaymentEventOutbox`로 복구합니다. 공동구매 결제 요청은 OrderEventOutbox로 보존하며 전건 성공도 마지막 결제 청크와 함께 저장합니다.
3. **동시성 제어**: 중복 결제·중복 정산을 막기 위해 핵심 트랜잭션에는 Redisson 분산락(`@DistributedLock`)과 JPA `@Version` 낙관적 락을 사용합니다. Toss 배치·단건 승인은 고정 주문번호로 조회하고 PG Idempotency-Key를 전달합니다. 기본 Mock PG와 환불의 영구 멱등성까지 보장하지는 않습니다.
4. **보안**: 서비스별 Spring Security와 JWT 필터로 인증합니다. 액세스 토큰의 `role` 클레임으로 payment/order/notification-service의 `/api/admin/**`를 ADMIN만 호출하게 막습니다. 메서드 단위 인가(`@PreAuthorize`)는 아직 적용되지 않았습니다. 빌링키는 DB에 AES로 암호화해 저장하고, 응답에서는 결제수단 정보를 마스킹합니다. 새 코드에서도 계좌·카드 등 민감 정보를 로그와 응답에 그대로 남기지 않습니다.
5. **테스트**: 새 기능과 버그 수정에는 테스트를 함께 작성합니다. 커버리지 측정(JaCoCo)은 아직 설정하지 않았습니다. 처리량 테스트의 측정 조건과 결과는 `docs/throughput-test.md`에 있습니다.

## Code Style
- Layered Architecture: Controller - Service - Repository 구조를 따릅니다.
- DTO Pattern: 엔티티를 외부에 직접 노출하지 않고 Request/Response DTO를 사용합니다.
- Naming Conventions: 변수·메서드는 camelCase, 클래스는 PascalCase, DB 테이블·컬럼은 snake_case를 사용합니다.
- Git Flow: Conventional Commits(feat:, fix:, docs:, refactor:, test:)를 따릅니다.

## 정산 AI 안내

`ANTHROPIC_API_KEY`가 있으면 Claude로 정산 제목·총액·참가자 금액 안내문을 생성합니다. 키워드·금액 대조에 실패하면 최대 3회 생성하고, 정산자는 후보를 선택하거나 직접 입력·생략할 수 있습니다. 생성 후보 반환은 저장과 별개입니다. 실제 금액 변경 시 저장 안내문을 비웁니다.

로컬 통합 실행은 `.env.example`의 `BILLING_KEY_SECRET`, `INTERNAL_SERVICE_KEY`를 설정한 뒤 6개 서비스를 구동합니다. `PAYMENT_ENCRYPTION_KEY`는 배치 결제 항목의 기존 암호화 키이며 생략 시 `BILLING_KEY_SECRET`을 사용합니다. 기존 DB를 사용할 때 저장 당시 암호화 키를 바꾸지 않습니다.

## 2026-12-08 신뢰성 보완

변경 API, 참가자 토큰, PG customerKey 발급 연결, 실제 발송 상태와 마이그레이션은 `docs/reliability-hardening.md`를 참고합니다. 비회원 변경은 `X-Participant-Token`으로 보호하며, 빌링 등록은 authKey/customerKey를 내부 결제 API에서 교환합니다. notification-service도 JWT_SECRET이 필요합니다.
