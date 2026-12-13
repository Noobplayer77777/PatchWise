package dev.patchwise.graph.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GraphEdgeJpaRepository extends JpaRepository<GraphEdgeEntity, Long> {

    List<GraphEdgeEntity> findByRepositoryIdOrderBySourceKeyAscTargetKeyAscRelationshipAsc(Long repositoryId);

    void deleteByRepositoryId(Long repositoryId);
}
