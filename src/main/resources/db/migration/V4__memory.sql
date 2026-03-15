alter table conversations add column if not exists memory_scope varchar(32) not null default 'NONE';
alter table conversations add column if not exists automatic_memory_read boolean not null default false;
alter table conversations add column if not exists memory_write_enabled boolean not null default false;

create table if not exists memories (
    id varchar(120) primary key,
    scope varchar(32) not null,
    project_id varchar(120),
    content clob not null,
    summary clob not null default '',
    embedding clob not null,
    embedding_norm double precision not null,
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    constraint fk_memories_project foreign key (project_id) references projects(id) on delete cascade
);

create index if not exists idx_memories_scope on memories(scope);
create index if not exists idx_memories_project_scope on memories(project_id, scope);
