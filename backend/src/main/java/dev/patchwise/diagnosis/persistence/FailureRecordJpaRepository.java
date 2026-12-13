package dev.patchwise.diagnosis.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FailureRecordJpaRepository extends JpaRepository<FailureRecordEntity, Long> {
}
