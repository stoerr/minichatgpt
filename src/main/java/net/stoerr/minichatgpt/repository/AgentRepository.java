package net.stoerr.minichatgpt.repository;

import java.util.List;
import net.stoerr.minichatgpt.model.AgentEntity;
import net.stoerr.minichatgpt.model.AgentEntityId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AgentRepository extends JpaRepository<AgentEntity, AgentEntityId> {

    List<AgentEntity> findByProjectId(String projectId);

    long countByProjectId(String projectId);

    void deleteByProjectId(String projectId);
}
