package dev.patchwise.graph.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GraphNodeJpaRepository extends JpaRepository<GraphNodeEntity, Long> {

    List<GraphNodeEntity> findByRepositoryIdOrderByNodeKeyAsc(Long repositoryId);

    void deleteByRepositoryId(Long repositoryId);
}
