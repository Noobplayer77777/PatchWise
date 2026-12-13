package dev.patchwise.patch.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PatchProposalJpaRepository extends JpaRepository<PatchProposalEntity, Long> {
}
