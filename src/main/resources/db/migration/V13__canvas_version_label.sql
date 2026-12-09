-- Optional user-given label for a canvas history entry (trimmed, max 200 chars).
ALTER TABLE canvas_versions ADD COLUMN label VARCHAR(200);
