package dev.patchwise.tests.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TestCaseJpaRepository extends JpaRepository<TestCaseEntity, Long> {

    List<TestCaseEntity> findByRepositoryIdOrderByClassNameAscMethodNameAsc(Long repositoryId);

    Optional<TestCaseEntity> findByRepositoryIdAndClassNameAndMethodName(
            Long repositoryId, String className, String methodName);

    void deleteByRepositoryId(Long repositoryId);
}
