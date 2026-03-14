alter table conversations add column if not exists linked_document_id varchar(120);
create index if not exists idx_conversations_linked_document on conversations(linked_document_id);
