package dev.patchwise.diagnosis.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProviderRunJpaRepository extends JpaRepository<ProviderRunEntity, Long> {

    List<ProviderRunEntity> findByFailureIdOrderByExecutedAtDesc(Long failureId);
}
