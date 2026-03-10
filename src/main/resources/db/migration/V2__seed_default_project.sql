merge into projects (id, name, description, notes, system_prompt, created_at, updated_at)
key(id)
values ('default', 'Default', '', '', '', current_timestamp(), current_timestamp());
