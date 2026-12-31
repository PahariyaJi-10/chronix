BEGIN;

CREATE TABLE IF NOT EXISTS app_users (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(320) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_app_users_email UNIQUE (email)
);

CREATE TABLE IF NOT EXISTS workspaces (
    id BIGSERIAL PRIMARY KEY,
    slug VARCHAR(100) NOT NULL,
    name VARCHAR(150) NOT NULL,
    system_workspace BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_workspaces_slug UNIQUE (slug)
);

CREATE TABLE IF NOT EXISTS workspace_members (
    id BIGSERIAL PRIMARY KEY,
    workspace_id BIGINT NOT NULL REFERENCES workspaces(id),
    user_id BIGINT NOT NULL REFERENCES app_users(id),
    role VARCHAR(20) NOT NULL,
    joined_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_workspace_member_user
        UNIQUE (workspace_id, user_id),
    CONSTRAINT ck_workspace_member_role
        CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER'))
);

INSERT INTO workspaces (
    slug, name, system_workspace, created_at
)
VALUES (
    'legacy', 'Legacy Chronix Workspace', TRUE, CURRENT_TIMESTAMP
)
ON CONFLICT (slug) DO NOTHING;

ALTER TABLE jobs
    ADD COLUMN IF NOT EXISTS workspace_id BIGINT;

UPDATE jobs
SET workspace_id = (
    SELECT id FROM workspaces WHERE slug = 'legacy'
)
WHERE workspace_id IS NULL;

ALTER TABLE jobs
    ALTER COLUMN workspace_id SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_jobs_workspace'
    ) THEN
        ALTER TABLE jobs
            ADD CONSTRAINT fk_jobs_workspace
            FOREIGN KEY (workspace_id) REFERENCES workspaces(id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_jobs_workspace_id
    ON jobs(workspace_id);

CREATE INDEX IF NOT EXISTS idx_workspace_members_user_id
    ON workspace_members(user_id);

COMMIT;