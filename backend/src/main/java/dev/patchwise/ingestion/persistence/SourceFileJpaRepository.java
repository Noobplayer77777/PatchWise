package dev.patchwise.ingestion.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SourceFileJpaRepository extends JpaRepository<SourceFileEntity, Long> {

    List<SourceFileEntity> findByRepositoryIdOrderByRelativePathAsc(Long repositoryId);
}
