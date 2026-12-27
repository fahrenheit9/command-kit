CREATE TABLE command_kit_execution (
    scope varchar[] /* [jooq ignore start] */ COLLATE "C" /* [jooq ignore stop] */ NOT NULL,
    retry_key uuid NOT NULL,
    command_id uuid NOT NULL,
    accepted_at text NOT NULL,
    command_type text NOT NULL,
    fingerprint text NOT NULL,
    result_format text NOT NULL,
    result_version integer NOT NULL CHECK (result_version > 0),
    result_bytes bytea,
    completed_at timestamptz,
    PRIMARY KEY (scope, retry_key),
    CHECK (completed_at IS NOT NULL OR result_bytes IS NULL)
);

CREATE INDEX command_kit_execution_completed_idx
    ON command_kit_execution (completed_at)
    WHERE completed_at IS NOT NULL;
