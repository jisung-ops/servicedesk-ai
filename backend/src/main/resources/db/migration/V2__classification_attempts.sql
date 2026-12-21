-- AI 분류 시도 횟수. 실패한 분류를 몇 번까지 다시 시도할지 판단한다.
ALTER TABLE ticket ADD COLUMN classification_attempts INT NOT NULL DEFAULT 0;

-- 다시 분류할 요청(PENDING·FAILED)을 찾는 조회용
CREATE INDEX idx_ticket_classification ON ticket (classification_status, created_at);
