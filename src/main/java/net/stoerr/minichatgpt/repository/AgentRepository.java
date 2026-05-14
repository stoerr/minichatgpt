package net.stoerr.minichatgpt.repository;

import net.stoerr.minichatgpt.model.AgentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AgentRepository extends JpaRepository<AgentEntity, String> {
}
