-- Rename the per-project "Agent" concept to "Advisor" (distinct from AI search agents).
ALTER TABLE agents RENAME TO advisors;
ALTER TABLE advisors RENAME CONSTRAINT fk_agents_project TO fk_advisors_project;
