package dev.patchwise.patch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.patchwise.patch.service.UnifiedDiffParser.ParsedDiff;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnifiedDiffParserTest {

    private final UnifiedDiffParser parser = new UnifiedDiffParser();

    @Test
    void parsesValidUnifiedDiff(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("src/Foo.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Foo {\n  int x() { return 0; }\n}\n");

        String diff = """
                --- a/src/Foo.java
                +++ b/src/Foo.java
                @@ -1,3 +1,3 @@
                 class Foo {
                -  int x() { return 0; }
                +  int x() { return 1; }
                 }
                """;

        ParsedDiff parsed = parser.parseAndValidate(diff, tempDir);

        assertThat(parsed.changedFiles()).containsExactly("src/Foo.java");
        assertThat(parsed.linesAdded()).isEqualTo(1);
        assertThat(parsed.linesRemoved()).isEqualTo(1);
        assertThat(parsed.hunkCount()).isEqualTo(1);
    }

    @Test
    void rejectsPathTraversalAbsolutePathsBinaryAndMalformedDiffs(@TempDir Path tempDir) throws IOException {
        String traversal = """
                --- a/../secret.txt
                +++ b/../secret.txt
                @@ -1,1 +1,1 @@
                -a
                +b
                """;
        assertThatThrownBy(() -> parser.parseAndValidate(traversal, tempDir))
                .isInstanceOf(InvalidPatchException.class)
                .hasMessageContaining("Path traversal");

        String unixAbsolute = """
                --- a//etc/passwd
                +++ b//etc/passwd
                @@ -1,1 +1,1 @@
                -a
                +b
                """;
        assertThatThrownBy(() -> parser.parseAndValidate(unixAbsolute, tempDir))
                .isInstanceOf(InvalidPatchException.class)
                .hasMessageContaining("Absolute file paths");

        String winAbsolute = """
                --- C:\\Windows\\win.ini
                +++ C:\\Windows\\win.ini
                @@ -1,1 +1,1 @@
                -a
                +b
                """;
        assertThatThrownBy(() -> parser.parseAndValidate(winAbsolute, tempDir))
                .isInstanceOf(InvalidPatchException.class)
                .hasMessageContaining("Absolute file paths");

        String binary = "GIT binary patch\nliteral 10\n";
        assertThatThrownBy(() -> parser.parseAndValidate(binary, tempDir))
                .isInstanceOf(InvalidPatchException.class)
                .hasMessageContaining("Binary patches");

        Path foo = tempDir.resolve("src/Foo.java");
        Files.createDirectories(foo.getParent());
        Files.writeString(foo, "class Foo {}\n");

        String malformed = """
                --- a/src/Foo.java
                +++ b/src/Foo.java
                @@ -1,5 +1,5 @@
                -only one line
                """;
        assertThatThrownBy(() -> parser.parseAndValidate(malformed, tempDir))
                .isInstanceOf(InvalidPatchException.class)
                .hasMessageContaining("do not match header");
    }
}
