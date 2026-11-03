-- Per-conversation chat provider override (blank/null = use global/server default).
ALTER TABLE conversations ADD COLUMN provider VARCHAR(20);
