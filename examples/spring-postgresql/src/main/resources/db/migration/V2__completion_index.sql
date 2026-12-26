CREATE INDEX command_kit_execution_completed_idx
    ON command_kit_execution (completed_at)
    WHERE completed_at IS NOT NULL;
