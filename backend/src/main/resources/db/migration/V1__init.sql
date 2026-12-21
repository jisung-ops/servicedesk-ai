-- 고객사
CREATE TABLE customer (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(30)  NOT NULL UNIQUE,
    name        VARCHAR(100) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);

-- 사용자: 고객사 직원(CUSTOMER)은 customer_id 필수, 담당자(AGENT)·관리자(ADMIN)는 없음
CREATE TABLE member (
    id             BIGSERIAL PRIMARY KEY,
    email          VARCHAR(200) NOT NULL UNIQUE,
    password_hash  VARCHAR(200) NOT NULL,
    name           VARCHAR(50)  NOT NULL,
    role           VARCHAR(20)  NOT NULL,
    customer_id    BIGINT REFERENCES customer (id),
    created_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT member_customer_role CHECK (
        (role = 'CUSTOMER' AND customer_id IS NOT NULL) OR (role <> 'CUSTOMER' AND customer_id IS NULL)
    )
);

CREATE SEQUENCE ticket_no_seq;

-- 고객 요청(SR)
CREATE TABLE ticket (
    id                     BIGSERIAL PRIMARY KEY,
    ticket_no              VARCHAR(20)  NOT NULL UNIQUE,
    customer_id            BIGINT       NOT NULL REFERENCES customer (id),
    requester_id           BIGINT       NOT NULL REFERENCES member (id),
    assignee_id            BIGINT REFERENCES member (id),
    title                  VARCHAR(200) NOT NULL,
    content                TEXT         NOT NULL,
    status                 VARCHAR(30)  NOT NULL,
    priority               VARCHAR(20)  NOT NULL,
    -- AI 분류 결과(분류 전·실패 시 NULL)
    type                   VARCHAR(30),
    module                 VARCHAR(50),
    sentiment              VARCHAR(20),
    classification_status  VARCHAR(20)  NOT NULL,
    due_at                 TIMESTAMPTZ  NOT NULL,
    resolved_at            TIMESTAMPTZ,
    created_at             TIMESTAMPTZ  NOT NULL,
    updated_at             TIMESTAMPTZ  NOT NULL,
    version                BIGINT       NOT NULL DEFAULT 0
);

-- 고객사 포털: 우리 회사 요청 최신순
CREATE INDEX idx_ticket_customer_created ON ticket (customer_id, created_at DESC);
-- 운영 콘솔: 상태별 + 기한 임박순
CREATE INDEX idx_ticket_status_due ON ticket (status, due_at);
-- 내 담당 목록
CREATE INDEX idx_ticket_assignee_status ON ticket (assignee_id, status);

-- 대화(고객 ↔ 담당자). internal = 담당자끼리만 보는 메모
CREATE TABLE ticket_comment (
    id          BIGSERIAL PRIMARY KEY,
    ticket_id   BIGINT      NOT NULL REFERENCES ticket (id),
    author_id   BIGINT      NOT NULL REFERENCES member (id),
    body        TEXT        NOT NULL,
    internal    BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_ticket_comment_ticket ON ticket_comment (ticket_id, created_at);

-- 처리 이력(감사 로그). actor_id가 NULL이면 시스템·AI가 한 일
CREATE TABLE ticket_history (
    id          BIGSERIAL PRIMARY KEY,
    ticket_id   BIGINT       NOT NULL REFERENCES ticket (id),
    actor_id    BIGINT REFERENCES member (id),
    action      VARCHAR(30)  NOT NULL,
    detail      VARCHAR(500) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_ticket_history_ticket ON ticket_history (ticket_id, created_at);
