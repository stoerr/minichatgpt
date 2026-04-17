alter table conversations alter column memory_scope set default 'none';
update conversations
set memory_scope = case
    when memory_scope is null or trim(memory_scope) = '' then 'none'
    when lower(memory_scope) in ('none', 'project', 'global') then lower(memory_scope)
    else 'none'
end;
update memories
set scope = case
    when scope is null or trim(scope) = '' then 'none'
    when lower(scope) in ('none', 'project', 'global') then lower(scope)
    else 'none'
end;
