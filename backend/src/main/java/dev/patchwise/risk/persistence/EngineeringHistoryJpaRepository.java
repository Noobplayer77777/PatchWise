package dev.patchwise.risk.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EngineeringHistoryJpaRepository extends JpaRepository<EngineeringHistoryEntity, Long> {

    List<EngineeringHistoryEntity> findByRepositoryIdOrderByRecordedAtDesc(Long repositoryId);
}
