package dev.patchwise.tests.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TestRunRecordJpaRepository extends JpaRepository<TestRunRecordEntity, Long> {

    List<TestRunRecordEntity> findByRepositoryIdOrderByExecutedAtDesc(Long repositoryId);
}
