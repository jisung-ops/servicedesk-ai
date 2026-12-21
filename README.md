# 서비스데스크 AI

고객사가 남긴 요청(SR)을 **AI가 분류하고 답변 초안을 만들고**, 담당자가 검토해 처리하는 고객 요청 관리 시스템입니다.
SI·솔루션 회사에서 고객사 요청을 접수하고 처리 기한 안에 해결하는 업무를 모델로 했습니다.

> 개발 진행 중 — 현재 **1차: 요청 처리 백엔드** 단계입니다. AI 분류와 화면(React)은 다음 단계에서 붙입니다.

## 기술 스택

| 영역 | 사용 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot 4.2, Spring Security 7, Spring Data JPA, Flyway |
| DB | PostgreSQL 17 (pgvector 이미지 — 이후 유사 요청 검색에 사용) |
| 테스트 | JUnit 5, MockMvc, Spring Security Test, Testcontainers |
| 예정 | Spring AI(Gemini), React + TypeScript + shadcn/ui + Recharts |

## 핵심 설계

| 주제 | 구현 |
|---|---|
| **고객사별 데이터 분리** | 고객사 직원은 자기 회사 요청만 조회·댓글 가능. 다른 회사 요청 번호로 접근하면 403이 아닌 **404**로 응답해 존재 여부도 알리지 않음 ([TicketService](backend/src/main/java/com/servicedesk/ticket/TicketService.java)) |
| **상태 흐름 관리** | 접수 → 배정 → 처리 중 → 고객 확인 → 완료. 허용되지 않은 이동(예: 접수 → 완료)은 409 ([TicketStatus](backend/src/main/java/com/servicedesk/ticket/TicketStatus.java)) |
| **동시에 "내가 맡기"** | `UPDATE … WHERE assignee IS NULL` 조건부 갱신 한 번으로 처리 → 두 담당자가 동시에 눌러도 한 명만 성공 ([TicketRepository](backend/src/main/java/com/servicedesk/ticket/TicketRepository.java)) |
| **동시 수정 방지** | 수정 API는 화면이 본 버전을 `If-Match` 헤더로 받고, 버전이 다르면 409. JPA `@Version`으로 이중 확인 |
| **영업일 기준 처리 기한** | 평일 09~18시, 주말·공휴일 제외로 기한과 남은 시간 계산 ([BusinessCalendar](backend/src/main/java/com/servicedesk/ticket/sla/BusinessCalendar.java)) |
| **처리 이력(감사 로그)** | 접수·배정·상태 변경·댓글을 누가 언제 했는지 쌓기만 하고 수정하지 않음 |
| **내부 메모** | 담당자끼리만 보는 댓글. 고객 API 응답에서는 제외 |
| **보안** | 세션 로그인 + 세션 고정 공격 방지, SPA용 CSRF(쿠키 → `X-XSRF-TOKEN` 헤더), 역할별 `@PreAuthorize`, 정렬 가능 항목 제한, 오류 응답은 RFC 9457 형식으로 내부 메시지 숨김 |

## 실행 방법

요구 사항: JDK 21, Docker Desktop

```bash
cd backend
./gradlew bootRun     # compose.yaml의 PostgreSQL이 자동으로 뜨고, 첫 실행 시 시연 데이터가 들어갑니다
```

### 시연 계정 (비밀번호 모두 `demo1234!`)

| 역할 | 이메일 | 이름 · 소속 |
|---|---|---|
| 고객사 직원 | `customer@hanbit.demo` | 이서연 · 한빛유통 |
| 고객사 직원 | `customer@daehan.demo` | 김도윤 · 대한물산 |
| 고객사 직원 | `customer@seojin.demo` | 박하은 · 서진건설 |
| 담당자 | `agent1@servicedesk.demo` / `agent2@servicedesk.demo` | 박지훈 / 최유나 |
| 관리자 | `admin@servicedesk.demo` | 정민수 |

고객사·사람 이름은 모두 지어낸 것입니다.

## API

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `/api/auth/csrf` | 모두 | CSRF 쿠키 발급 |
| POST | `/api/auth/login` | 모두 | 로그인 (세션) |
| POST | `/api/auth/logout` | 로그인 | 로그아웃 |
| GET | `/api/auth/me` | 로그인 | 내 정보 |
| POST | `/api/tickets` | 고객사 직원 | 요청 등록 |
| GET | `/api/tickets?status=&unassigned=&mine=&dueSoon=&q=&page=&size=&sort=` | 로그인 | 목록 (고객사 직원은 자기 회사만) |
| GET | `/api/tickets/{id}` | 로그인 | 상세 + 대화 (+ 담당자에게만 처리 이력) |
| POST | `/api/tickets/{id}/comments` | 로그인 | 댓글. 담당자는 `internal`(내부 메모), `waitForCustomer`(답변 후 고객 확인 요청) |
| POST | `/api/tickets/{id}/confirm` | 고객사 직원 | 고객 확인 → 완료 |
| POST | `/api/tickets/{id}/claim` | 담당자·관리자 | 내가 맡기 |
| PATCH | `/api/tickets/{id}/assignee` | 관리자 | 담당자 지정 (`If-Match: 버전`) |
| PATCH | `/api/tickets/{id}/status` | 담당자·관리자 | 상태 변경 (`If-Match: 버전`) |

## 테스트

```bash
cd backend
./gradlew test
```

| 종류 | 내용 |
|---|---|
| 단위 | 영업일 기한 계산(주말·공휴일·영업시간 밖 접수), 상태 이동 규칙, 요청 번호 형식 |
| 웹 보안 | 로그인 없으면 401, CSRF 없으면 403, 역할별 403, 입력 검사 400, 헤더 누락·깨진 JSON도 500이 아닌 400 |
| 통합 (Testcontainers) | 실제 PostgreSQL로 고객사별 데이터 분리, **동시 "내가 맡기" 경쟁**, 대화 흐름(내부 메모 숨김), 낡은 버전 거부. Docker가 없으면 건너뜀 |
