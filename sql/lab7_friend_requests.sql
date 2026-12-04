BEGIN;

CREATE TABLE IF NOT EXISTS friend_requests (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    from_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    to_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (from_id <> to_id),
    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_friend_requests_pending_pair
    ON friend_requests (LEAST(from_id, to_id), GREATEST(from_id, to_id))
    WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_friend_requests_recipient
    ON friend_requests (to_id, date DESC, id DESC);

COMMIT;
