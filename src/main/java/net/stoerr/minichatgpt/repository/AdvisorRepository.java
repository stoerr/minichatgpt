package net.stoerr.minichatgpt.repository;

import java.util.List;
import net.stoerr.minichatgpt.model.AdvisorEntity;
import net.stoerr.minichatgpt.model.AdvisorEntityId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AdvisorRepository extends JpaRepository<AdvisorEntity, AdvisorEntityId> {

    List<AdvisorEntity> findByProjectId(String projectId);

    long countByProjectId(String projectId);

    void deleteByProjectId(String projectId);
}
