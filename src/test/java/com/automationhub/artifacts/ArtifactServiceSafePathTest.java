package com.automationhub.artifacts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ArtifactServiceSafePathTest {

    @TempDir
    Path tempDir;

    @Test
    void acceptsRelativeArtifactPath() {
        Path root = tempDir.resolve("artifacts").toAbsolutePath().normalize();
        Path file = ArtifactService.safeArtifactFile(root, "artifacts/screenshots/RUN-1/step.png");
        assertNotNull(file);
        assertEquals(root.resolve("screenshots/RUN-1/step.png").normalize(), file);
    }

    @Test
    void rejectsPathTraversal() {
        Path root = tempDir.resolve("artifacts").toAbsolutePath().normalize();
        assertNull(ArtifactService.safeArtifactFile(root, "artifacts/../secrets.txt"));
        assertNull(ArtifactService.safeArtifactFile(root, "../../etc/passwd"));
        assertNull(ArtifactService.safeArtifactFile(root, "/tmp/evil.png"));
    }
}
