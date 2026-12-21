# 서비스데스크 AI

고객사가 남긴 요청(SR)을 **AI가 분류하고 답변 초안을 만들고**, 담당자가 검토해 처리하는 고객 요청 관리 시스템입니다.
SI·솔루션 회사에서 고객사 요청을 접수하고 처리 기한 안에 해결하는 업무를 모델로 했습니다.

> 개발 진행 중 — **요청 처리 백엔드**와 **AI 요청 분류**까지 구현했습니다. 답변 초안·유사 요청 검색·화면(React)은 다음 단계입니다.

## 기술 스택

| 영역 | 사용 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot 4.2, Spring Security 7, Spring Data JPA, Flyway |
| AI | Spring AI 2.1 + Google Gemini (구조화 출력) |
| DB | PostgreSQL 17 (pgvector 이미지 — 이후 유사 요청 검색에 사용) |
| 테스트 | JUnit 5, MockMvc, Spring Security Test, Testcontainers |
| 예정 | pgvector 유사 요청 검색, React + TypeScript + shadcn/ui + Recharts |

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
| **AI 요청 분류** | 등록이 커밋된 뒤 백그라운드에서 유형·업무 영역·고객 감정·긴급도를 분류하고, 긴급도에 맞춰 처리 기한을 다시 계산. 요청 등록은 AI를 기다리지 않음 ([TicketClassificationService](backend/src/main/java/com/servicedesk/ticket/ai/TicketClassificationService.java)) |
| **AI 실패에 대비** | AI가 실패해도 접수는 정상 처리되고 FAILED로 남음 → 주기 작업이 최대 3회까지 다시 시도. 모델 응답을 기다리는 동안 DB 트랜잭션을 열지 않고, 그사이 담당자가 요청을 고쳤으면(버전 충돌) 최신 상태를 다시 읽어 반영 |
| **담당자 판단 우선** | 담당자가 분류를 직접 고치면 MANUAL이 되어 AI가 덮어쓰지 않음. 필요하면 담당자가 AI 재분류를 요청 |
| **프롬프트 주입 방어** | 고객 글은 시스템 지시와 분리된 메시지로, `<request>` 태그 안에 넣어 보냄. 응답은 정해진 enum 값만 받아서 그 밖의 값은 실패로 처리 ([GeminiTicketClassifier](backend/src/main/java/com/servicedesk/ticket/ai/GeminiTicketClassifier.java)) |
| **키 없이도 실행** | API 키가 없으면 키워드 규칙 분류기로 대신해서, 앱과 테스트가 그대로 돌아감 |

## 실행 방법

요구 사항: JDK 21, Docker Desktop

```bash
cd backend
./gradlew bootRun     # compose.yaml의 PostgreSQL이 자동으로 뜨고, 첫 실행 시 시연 데이터가 들어갑니다
```

Gemini로 분류하려면 [Google AI Studio](https://aistudio.google.com/apikey)에서 API 키를 받아 `gemini` 프로필로 실행합니다. 키가 없으면 키워드 규칙으로 분류합니다.

```bash
GEMINI_API_KEY=발급받은_키 ./gradlew bootRun --args='--spring.profiles.active=gemini'
# 모델을 바꾸려면 GEMINI_MODEL=gemini-3.5-flash-lite 처럼 지정
```

Windows PowerShell에서는:

```powershell
$env:GEMINI_API_KEY = "발급받은_키"
./gradlew bootRun --args="--spring.profiles.active=gemini"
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
| PATCH | `/api/tickets/{id}/classification` | 담당자·관리자 | 분류 직접 수정 (`If-Match: 버전`). 이후 AI가 덮어쓰지 않음 |
| POST | `/api/tickets/{id}/classify` | 담당자·관리자 | AI로 다시 분류하고 결과 반환 |

## 테스트

```bash
cd backend
./gradlew test
```

| 종류 | 내용 |
|---|---|
| 단위 | 영업일 기한 계산(주말·공휴일·영업시간 밖 접수), 상태 이동 규칙, 요청 번호 형식, 분류 반영 규칙(MANUAL 보호, 완료된 요청은 기한 유지) |
| AI 분류기 | 가짜 모델로 Gemini 분류기의 프롬프트 형식(고객 글 분리·길이 제한)과 응답 검증, 키워드 분류기의 분류 결과 |
| 웹 보안 | 로그인 없으면 401, CSRF 없으면 403, 역할별 403, 입력 검사 400, 헤더 누락·깨진 JSON도 500이 아닌 400 |
| 통합 (Testcontainers) | 실제 PostgreSQL로 고객사별 데이터 분리, **동시 "내가 맡기" 경쟁**, 대화 흐름(내부 메모 숨김), 낡은 버전 거부, 등록 후 자동 분류와 기한 재계산, 분류 실패 → 재시도, 직접 수정한 분류 보호. Docker가 없으면 건너뜀 |
