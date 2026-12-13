package dev.patchwise.patch.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatchVerificationJpaRepository extends JpaRepository<PatchVerificationEntity, Long> {

    List<PatchVerificationEntity> findByPatchIdOrderByVerifiedAtDesc(Long patchId);
}
