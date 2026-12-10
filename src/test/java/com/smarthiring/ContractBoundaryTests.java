package com.smarthiring;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ContractBoundaryTests {
    @Test
    void skeletonDeclaresNoHttpRoutes() throws IOException {
        Path mainSources = Path.of("src", "main", "java");
        String sources;
        try (var paths = Files.walk(mainSources)) {
            sources = paths.filter(path -> path.toString().endsWith(".java"))
                    .map(path -> {
                        try {
                            return Files.readString(path);
                        } catch (IOException exception) {
                            throw new RuntimeException(exception);
                        }
                    })
                    .reduce("", (left, right) -> left + right);
        }
        assertThat(sources)
                .doesNotContain("@RequestMapping", "@GetMapping", "@PostMapping", "@PatchMapping", "@DeleteMapping", "@PutMapping");
    }
}
