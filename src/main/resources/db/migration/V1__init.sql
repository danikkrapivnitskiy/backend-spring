CREATE TABLE app_user (
    id           text PRIMARY KEY, -- JWT "sub"
    display_name text        NOT NULL,
    created_at   timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL
);

CREATE TABLE category (
    id   bigint PRIMARY KEY,
    name text   NOT NULL UNIQUE
);

INSERT INTO category (id, name) VALUES
    (1, 'Work'),
    (2, 'Personal'),
    (3, 'Study'),
    (4, 'Health'),
    (5, 'Finance');

CREATE TABLE task (
    id          uuid PRIMARY KEY,
    owner_id    text        NOT NULL REFERENCES app_user (id),
    category_id bigint      REFERENCES category (id),
    title       text        NOT NULL,
    description text,
    status      varchar(20) NOT NULL
        CONSTRAINT task_status_check CHECK (status IN ('TODO', 'IN_PROGRESS', 'DONE', 'CANCELLED')),
    due_date    timestamptz,
    version     bigint      NOT NULL,
    created_at  timestamptz NOT NULL,
    updated_at  timestamptz NOT NULL
);

-- Serve the owner-scoped list query: filter by owner (+ status), newest first, id as tie-breaker
CREATE INDEX idx_task_owner_status_created ON task (owner_id, status, created_at DESC, id DESC);
CREATE INDEX idx_task_owner_created ON task (owner_id, created_at DESC, id DESC);
CREATE INDEX idx_task_category ON task (category_id);

-- No FK to app_user: the key row is inserted before the user upsert
CREATE TABLE idempotency_key (
    user_id         text        NOT NULL,
    key             uuid        NOT NULL,
    request_hash    text        NOT NULL,
    response_status int         NOT NULL,
    response_headers text,
    response_body   text,
    resource_id     uuid,
    created_at      timestamptz NOT NULL,
    expires_at      timestamptz NOT NULL,
    PRIMARY KEY (user_id, key)
);

CREATE INDEX idx_idempotency_key_expires ON idempotency_key (expires_at);
