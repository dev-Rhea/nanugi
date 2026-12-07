# Settlement Notifications Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 네 요구사항의 현재 브랜치 누락을 보완한다.
**Architecture:** 기존 payment-service / notification-service 구조를 유지한다. 정산 요약 서비스, 안정된 이벤트 ID와 Redis 선점, 기존 Outbox 재시도 및 JWT 인가를 연결한다.
**Tech Stack:** Java 21, Spring Boot 4, JPA, Kafka, Redis, RetryTemplate, JUnit 5.
**Spec:** docs/superpowers/specs/2026-12-07-settlement-notifications.md

## Global Constraints
- 기존 미추적 파일 보존. 최초 구현에서는 병합·커밋·푸시하지 않았고, 이후 사용자 명시 요청에 따라 원격 dev 통합과 커밋·푸시를 진행했다.
- 금액은 BigDecimal. 계좌·토큰·AI 원문은 로그에 남기지 않는다.

## Review Focus
- AI 틀린 참가자 금액과 빈 응답은 검증 통과 불가.
- API 장애 시 무한 재생성 없이 직접 입력·생략 가능.
- Kafka 재전달에서 성공한 참가자는 다시 발송하지 않음.
- 카카오 실패/토큰 누락은 성공으로 acknowledge하지 않음.
- 일반 사용자와 역할 없는 토큰은 관리자 API 접근 불가.

### Task 1: 정산 안내문
**Files:** payment-service ai/, service/SettlementSummaryService.java, controller/SettlementSummaryController.java, common Settlement, SettlementResponse, 관련 테스트.
**Interfaces:** generate(id, memberId) -> SummaryResult, select(id, memberId, text) -> SettlementResponse.
- [x] 실패 테스트: 생성·검증·재생성·소유권·생략·API 실패.
- [x] 관련 Gradle 테스트 RED 확인.
- [x] Claude RestClient와 키워드 검증, 선택/생략 API 구현.
- [x] 관련 테스트 GREEN 확인.

### Task 2: 카카오 발송 및 재전달
**Files:** 양 서비스 Settlement*Event, SettlementEventPublisher, notification KakaoAlimTalkService, consumer, template, Redis 의존성, 관련 테스트.
**Interfaces:** eventId/bank/accountNumber/summary JSON 필드. sendSettlementRequest/sendPaymentReminder 예외 시 재전달.
- [x] 실패 테스트: 개인별 메시지·중복 선점·부분 실패 후 재시도·카카오 실패 응답.
- [x] 관련 Gradle 테스트 RED 확인.
- [x] eventId와 Redis 선점 및 오류 전파 구현.
- [x] 관련 테스트 GREEN 확인.

### Task 3: Outbox와 관리자
**Files:** publisher, NotificationOutbox, NotificationRetryService, 관리자 응답 DTO, 양 서비스 JWT, SecurityConfig, 관련 테스트.
**Interfaces:** 기존 RetryTemplate과 60000ms 스케줄 유지, 수동 재시도 시 카운트 초기화.
- [x] 실패 테스트: 발행 전 저장·동일 eventId 재발행·수동 재시도 초기화·JWT 역할 인가.
- [x] 관련 Gradle 테스트 RED 확인.
- [x] 기존 원격 역할 처리와 로컬 Outbox 보완.
- [x] 관련 테스트 GREEN 후 ./gradlew test 전체 실행.

## Execution ledger
- Baseline: 관련 모듈 Gradle test 성공(기존 결과 UP-TO-DATE); notification-service 테스트 없음.
- Ruling: 현재 체크아웃에서 직접 실행 — 사용자 명시 구현 요청과 기존 미추적 작업 보존.

- Task 1: complete — 생성 후보는 저장하지 않고 검증 후 반환; 최대 3회, 직접 선택/생략 및 소유권 테스트 통과.
- Task 2: complete — Kafka 실패 전파, eventId/계좌/안내문 전달, 성공자 재전달 억제 테스트 통과.
- Task 3: implemented — Outbox 커밋 후 REQUIRES_NEW 발행, 행 잠금, 1분 스케줄, 수동 예산 초기화, 관리자 역할 제어.
- Ruling: 발행 중 프로세스 종료에 대비해 실패 시만 저장하는 기존 방식을 접수 선저장 + 커밋 후 즉시 발행으로 변경.
- Review: 별도 리뷰에서 발송 전 Redis 선점 유실과 추가 모순 금액 검증 우회를 발견. 처리 리스(60초)와 완료(7일) 상태 분리 및 금액 개수 대조로 수정. 실제 Redis Lua/리스 만료 테스트 통과.
- Full suite: 첫 실행 Redis 인증 오류로 20건 실패. 별도 16379 Redis로 재실행 시 기존 ConcurrentPaymentLockTest의 2개 테스트만 실패. 최종 전체 95개 중 93개 통과, 기존 분산락 AOP 2개 실패. 이번 기능 테스트 26개 별도 실행 모두 통과. 상세: docs/settlement-notification-implementation.md.

- 원격 dev 통합: 전체 테스트 188개 통과(실패·스킵 0), bootJar 및 Docker Compose 구성 검증 성공.
