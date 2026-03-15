alter table conversations add column if not exists favorite boolean not null default false;
create index if not exists idx_conversations_project_favorite_updated on conversations(project_id, favorite, updated_at);
