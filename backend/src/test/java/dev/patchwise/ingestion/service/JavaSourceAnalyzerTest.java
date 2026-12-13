package dev.patchwise.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.patchwise.ingestion.model.ParseStatus;
import dev.patchwise.ingestion.model.ParsedFile;
import dev.patchwise.ingestion.model.ParsedType;
import dev.patchwise.ingestion.model.RepoAnalysisResult;
import dev.patchwise.ingestion.model.TypeKind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaSourceAnalyzerTest {

    private final JavaSourceDiscovery discovery = new JavaSourceDiscovery();
    private final JavaSourceAnalyzer analyzer = new JavaSourceAnalyzer(discovery);

    @Test
    void analyzesNestedSampleRepositoryWithFieldsMethodsAndLocations() throws IOException {
        Path sampleRepo = Path.of("..", "samples", "inventory-service");

        RepoAnalysisResult result = analyzer.analyze(sampleRepo);

        assertThat(result.totalFiles()).isEqualTo(4);
        assertThat(result.parsedFiles()).isEqualTo(4);
        assertThat(result.failedFiles()).isZero();
        assertThat(result.totalTypes()).isEqualTo(5); // ItemStatus, Item, PricingPolicy, InventoryService, Snapshot
        assertThat(result.totalMethods()).isEqualTo(8);
        assertThat(result.totalFields()).isEqualTo(7);
        assertThat(result.totalImports()).isEqualTo(9);

        ParsedType snapshotType = result.files().stream()
                .flatMap(file -> file.types().stream())
                .filter(type -> type.name().equals("Snapshot"))
                .findFirst()
                .orElseThrow();

        assertThat(snapshotType.kind()).isEqualTo(TypeKind.CLASS);
        assertThat(snapshotType.qualifiedName()).isEqualTo("com.example.inventory.service.InventoryService.Snapshot");
        assertThat(snapshotType.location()).isNotNull();
        assertThat(snapshotType.location().startLine()).isGreaterThan(0);
        assertThat(snapshotType.fields()).hasSize(2);
        assertThat(snapshotType.methods()).hasSize(2);
    }

    @Test
    void ignoresBuildVcsNodeModulesAndGeneratedFiles(@TempDir Path tempDir) throws IOException {
        writeFile(tempDir.resolve("src/main/java/app/Main.java"), "package app; public class Main { int x; }");
        writeFile(tempDir.resolve(".git/hooks/Sample.java"), "public class GitIgnored {}");
        writeFile(tempDir.resolve("build/classes/BuildIgnored.java"), "public class BuildIgnored {}");
        writeFile(tempDir.resolve("target/generated-sources/TargetIgnored.java"), "public class TargetIgnored {}");
        writeFile(tempDir.resolve("node_modules/pkg/JsIgnored.java"), "public class JsIgnored {}");
        writeFile(tempDir.resolve("generated/GenIgnored.java"), "public class GenIgnored {}");
        writeFile(tempDir.resolve("src/main/java/app/Main_.java"), "package app; public class Main_ {}");

        RepoAnalysisResult result = analyzer.analyze(tempDir);

        assertThat(result.totalFiles()).isEqualTo(1);
        assertThat(result.files().get(0).relativePath()).isEqualTo("src/main/java/app/Main.java");
    }

    @Test
    void handlesMalformedJavaWithoutAbortingScan(@TempDir Path tempDir) throws IOException {
        writeFile(tempDir.resolve("src/Valid.java"), "package p; public class Valid { public void ok() {} }");
        writeFile(tempDir.resolve("src/Broken.java"), "package p; public class Broken { public void ( }");

        RepoAnalysisResult result = analyzer.analyze(tempDir);

        assertThat(result.totalFiles()).isEqualTo(2);
        assertThat(result.parsedFiles()).isEqualTo(1);
        assertThat(result.failedFiles()).isEqualTo(1);
        assertThat(result.totalTypes()).isEqualTo(1);

        ParsedFile broken = result.files().stream()
                .filter(f -> f.relativePath().equals("src/Broken.java"))
                .findFirst()
                .orElseThrow();
        assertThat(broken.status()).isEqualTo(ParseStatus.FAILED);
        assertThat(broken.errorMessage()).isNotBlank();
    }

    @Test
    void handlesEmptyRepository(@TempDir Path tempDir) throws IOException {
        RepoAnalysisResult result = analyzer.analyze(tempDir);

        assertThat(result.totalFiles()).isZero();
        assertThat(result.parsedFiles()).isZero();
        assertThat(result.failedFiles()).isZero();
        assertThat(result.files()).isEmpty();
    }

    private void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }
}
