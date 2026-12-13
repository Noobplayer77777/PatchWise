package dev.patchwise.ingestion.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CodeTypeJpaRepository extends JpaRepository<CodeTypeEntity, Long> {

    List<CodeTypeEntity> findBySourceFileRepositoryIdOrderByQualifiedNameAsc(Long repositoryId);
}
