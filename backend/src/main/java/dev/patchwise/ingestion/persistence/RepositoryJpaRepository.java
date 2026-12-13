package dev.patchwise.ingestion.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepositoryJpaRepository extends JpaRepository<RepositoryEntity, Long> {

    Optional<RepositoryEntity> findByRootPath(String rootPath);
}
