-- Scope agents to a project. Existing global agents are assigned to the default project.
ALTER TABLE agents ADD COLUMN project_id VARCHAR(120) NOT NULL DEFAULT 'default';
ALTER TABLE agents DROP PRIMARY KEY;
ALTER TABLE agents ADD PRIMARY KEY (project_id, id);
ALTER TABLE agents ADD CONSTRAINT fk_agents_project FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE;
