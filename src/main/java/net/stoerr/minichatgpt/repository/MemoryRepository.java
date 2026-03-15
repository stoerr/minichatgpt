package net.stoerr.minichatgpt.repository;

import java.util.List;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemoryRepository extends JpaRepository<MemoryEntity, String> {

    List<MemoryEntity> findByScopeOrderByUpdatedAtDesc(MemoryScope scope);

    List<MemoryEntity> findByProject_IdAndScopeOrderByUpdatedAtDesc(String projectId, MemoryScope scope);
}
