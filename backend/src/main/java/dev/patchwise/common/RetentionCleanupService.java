package dev.patchwise.common;

import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.persistence.FailureRecordJpaRepository;
import dev.patchwise.patch.persistence.PatchProposalEntity;
import dev.patchwise.patch.persistence.PatchProposalJpaRepository;
import dev.patchwise.tests.persistence.TestRunRecordEntity;
import dev.patchwise.tests.persistence.TestRunRecordJpaRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cleans up stale temporary worktrees/copies and enforces data retention limits.
 */
@Service
public class RetentionCleanupService {

    private final RetentionProperties properties;
    private final TestRunRecordJpaRepository testRunRecordJpaRepository;
    private final FailureRecordJpaRepository failureRecordJpaRepository;
    private final PatchProposalJpaRepository patchProposalJpaRepository;

    public RetentionCleanupService(
            RetentionProperties properties,
            TestRunRecordJpaRepository testRunRecordJpaRepository,
            FailureRecordJpaRepository failureRecordJpaRepository,
            PatchProposalJpaRepository patchProposalJpaRepository) {
        this.properties = properties;
        this.testRunRecordJpaRepository = testRunRecordJpaRepository;
        this.failureRecordJpaRepository = failureRecordJpaRepository;
        this.patchProposalJpaRepository = patchProposalJpaRepository;
    }

    @Transactional
    public CleanupReport runCleanup() throws IOException {
        Instant dbCutoff = Instant.now().minus(Duration.ofDays(properties.getMaxAgeDays()));
        Instant tempCutoff = Instant.now().minus(Duration.ofMinutes(properties.getMaxTempAgeMinutes()));

        List<PatchProposalEntity> expiredPatches = patchProposalJpaRepository.findAll().stream()
                .filter(p -> p.getCreatedAt().isBefore(dbCutoff))
                .toList();
        patchProposalJpaRepository.deleteAll(expiredPatches);

        List<FailureRecordEntity> expiredFailures = failureRecordJpaRepository.findAll().stream()
                .filter(f -> f.getFailedAt().isBefore(dbCutoff))
                .toList();
        failureRecordJpaRepository.deleteAll(expiredFailures);

        List<TestRunRecordEntity> expiredRuns = testRunRecordJpaRepository.findAll().stream()
                .filter(r -> r.getExecutedAt().isBefore(dbCutoff))
                .toList();
        testRunRecordJpaRepository.deleteAll(expiredRuns);

        int removedTempDirs = cleanupStaleTempDirectories(tempCutoff);

        return new CleanupReport(
                removedTempDirs,
                expiredRuns.size(),
                expiredFailures.size(),
                expiredPatches.size(),
                properties.getMaxAgeDays(),
                properties.getMaxTempAgeMinutes());
    }

    private int cleanupStaleTempDirectories(Instant cutoff) throws IOException {
        Path tempRoot = Path.of(System.getProperty("java.io.tmpdir"));
        if (!Files.isDirectory(tempRoot)) {
            return 0;
        }
        int deleted = 0;
        try (var stream = Files.list(tempRoot)) {
            List<Path> candidates = stream
                    .filter(Files::isDirectory)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith("patchwise-worktree-")
                                || name.startsWith("patchwise-copy-")
                                || name.startsWith("patchwise-base-")
                                || name.startsWith("patchwise-target-");
                    })
                    .toList();

            for (Path dir : candidates) {
                Instant modified = Files.getLastModifiedTime(dir).toInstant();
                if (modified.isBefore(cutoff)) {
                    deleteRecursively(dir);
                    deleted++;
                }
            }
        }
        return deleted;
    }

    private void deleteRecursively(Path dir) throws IOException {
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort cleanup
                }
            });
        }
    }

    public record CleanupReport(
            int removedTempDirectories,
            int removedTestRuns,
            int removedFailureRecords,
            int removedPatchProposals,
            int maxAgeDays,
            int maxTempAgeMinutes) {
    }

    @Component
    @ConfigurationProperties(prefix = "patchwise.retention")
    public static class RetentionProperties {
        private int maxAgeDays = 30;
        private int maxTempAgeMinutes = 30;

        public int getMaxAgeDays() {
            return maxAgeDays;
        }

        public void setMaxAgeDays(int maxAgeDays) {
            this.maxAgeDays = maxAgeDays;
        }

        public int getMaxTempAgeMinutes() {
            return maxTempAgeMinutes;
        }

        public void setMaxTempAgeMinutes(int maxTempAgeMinutes) {
            this.maxTempAgeMinutes = maxTempAgeMinutes;
        }
    }
}
