update conversations
set memory_scope = case
    when memory_scope is null or trim(memory_scope) = '' then 'none'
    when lower(trim(memory_scope)) in ('none', 'project', 'global') then lower(trim(memory_scope))
    else 'none'
end;

update memories
set scope = case
    when scope is null or trim(scope) = '' then 'none'
    when lower(trim(scope)) in ('none', 'project', 'global') then lower(trim(scope))
    else 'none'
end;

