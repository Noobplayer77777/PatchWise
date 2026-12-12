package dev.patchwise.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.patchwise.parser.JavaRepoScanner.RepoScanReport;
import dev.patchwise.parser.JavaRepoScanner.ScannedFile;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class JavaRepoScannerTest {

    private final JavaRepoScanner scanner = new JavaRepoScanner();

    @Test
    void scansSampleRepositoryAndReportsFilesTypesMethodsAndImports() throws IOException {
        Path sampleRepo = Path.of("..", "samples", "mini-calculator");

        RepoScanReport report = scanner.scan(sampleRepo);

        assertThat(report.parseErrors()).isEmpty();
        assertThat(report.totalFiles()).isEqualTo(3);
        assertThat(report.totalTypes()).isEqualTo(3);
        assertThat(report.totalMethods()).isEqualTo(5);
        assertThat(report.totalImports()).isEqualTo(1);

        ScannedFile calculatorFile = report.files().stream()
                .filter(f -> f.relativePath().endsWith("Calculator.java"))
                .findFirst()
                .orElseThrow();

        assertThat(calculatorFile.packageName()).isEqualTo("com.example.calc");
        assertThat(calculatorFile.imports()).containsExactly("java.util.Objects");
        assertThat(calculatorFile.types()).hasSize(1);
        assertThat(calculatorFile.types().get(0).name()).isEqualTo("Calculator");
        assertThat(calculatorFile.types().get(0).kind()).isEqualTo("class");
        assertThat(calculatorFile.types().get(0).methods()).hasSize(4);
    }

    @Test
    void throwsOnMissingDirectory() {
        assertThatThrownBy(() -> scanner.scan(Path.of("does-not-exist")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not exist");
    }
}
