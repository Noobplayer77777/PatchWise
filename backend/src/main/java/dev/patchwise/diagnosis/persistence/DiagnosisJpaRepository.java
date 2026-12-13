package dev.patchwise.diagnosis.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DiagnosisJpaRepository extends JpaRepository<DiagnosisEntity, Long> {
}
