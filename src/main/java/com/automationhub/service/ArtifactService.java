package com.automationhub.service;

import com.automationhub.dto.ArtifactResponse;
import com.automationhub.dto.DeleteArtifactsResponse;
import com.automationhub.entity.TestRun;
import com.automationhub.entity.TestSuite;
import com.automationhub.repository.TestRunRepository;
import com.automationhub.repository.TestSuiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class ArtifactService {

    private final TestRunRepository testRunRepository;
    private final TestSuiteRepository testSuiteRepository;

    @Value("${artifacts.dir:artifacts}")
    private String artifactsDir = "artifacts";

    public List<ArtifactResponse> list(String type) {
        Path root = artifactRoot();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        String wanted = normalizeType(type);
        List<ArtifactResponse> items = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root, 4)) {
            walk.filter(Files::isRegularFile).forEach(file -> {
                ArtifactResponse item = toArtifact(root, file);
                if (item == null) {
                    return;
                }
                if (wanted != null && !wanted.equals(item.getType())) {
                    return;
                }
                items.add(item);
            });
        } catch (IOException ignored) {
            return List.of();
        }
        items.sort(Comparator.comparing(ArtifactResponse::getCreatedAt, Comparator.nullsLast(String::compareTo)).reversed());
        return items;
    }

    public DeleteArtifactsResponse delete(List<String> ids) {
        List<String> deleted = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        if (ids == null || ids.isEmpty()) {
            return DeleteArtifactsResponse.builder().deleted(deleted).skipped(skipped).build();
        }
        Path root = artifactRoot();
        for (String id : ids) {
            Path file = safeArtifactFile(root, id);
            if (file == null || !Files.isRegularFile(file)) {
                skipped.add(id);
                continue;
            }
            try {
                Files.deleteIfExists(file);
                deleted.add(id);
                deleteEmptyParents(root, file.getParent());
            } catch (IOException exception) {
                skipped.add(id);
            }
        }
        return DeleteArtifactsResponse.builder().deleted(deleted).skipped(skipped).build();
    }

    Path artifactRoot() {
        return Paths.get(artifactsDir == null ? "artifacts" : artifactsDir).toAbsolutePath().normalize();
    }

    static Path safeArtifactFile(Path root, String id) {
        if (!StringUtils.hasText(id)) {
            return null;
        }
        String relative = id.trim().replace('\\', '/');
        if (relative.startsWith("artifacts/")) {
            relative = relative.substring("artifacts/".length());
        }
        if (relative.contains("..") || relative.startsWith("/") || relative.contains(":")) {
            return null;
        }
        Path file = root.resolve(relative).normalize();
        if (!file.startsWith(root)) {
            return null;
        }
        return file;
    }

    private void deleteEmptyParents(Path root, Path directory) {
        Path current = directory;
        while (current != null && current.startsWith(root) && !current.equals(root)) {
            try {
                if (!Files.isDirectory(current)) {
                    return;
                }
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(current)) {
                    if (stream.iterator().hasNext()) {
                        return;
                    }
                }
                Files.deleteIfExists(current);
                current = current.getParent();
            } catch (IOException ignored) {
                return;
            }
        }
    }

    private ArtifactResponse toArtifact(Path root, Path file) {
        Path relative = root.relativize(file);
        if (relative.getNameCount() < 2) {
            return null;
        }
        String fileName = file.getFileName().toString();
        if (fileName.startsWith(".") || fileName.equalsIgnoreCase(".DS_Store")) {
            return null;
        }
        if (fileName.matches("(?i)[0-9a-f]{32}\\.(webm|mp4)")) {
            return null;
        }
        String folder = relative.getName(0).toString().toLowerCase(Locale.ROOT);
        String type = folderToType(folder, fileName);
        if (type == null) {
            return null;
        }
        String runId = relative.getName(1).toString();
        if (runId.startsWith(".")) {
            return null;
        }
        TestRun run = testRunRepository.findByRunId(runId).orElse(null);
        String suiteName = runId;
        String environment = "UAT";
        if (run != null) {
            environment = run.getEnvironment() != null ? run.getEnvironment().name() : "UAT";
            suiteName = suiteName(run);
        }
        Instant modified = Instant.now();
        try {
            modified = Files.getLastModifiedTime(file).toInstant();
        } catch (IOException ignored) {
            // keep now
        }
        long size = 0;
        try {
            size = Files.size(file);
        } catch (IOException ignored) {
            // keep 0
        }
        String path = "artifacts/" + relative.toString().replace('\\', '/');
        return ArtifactResponse.builder()
                .id(path)
                .runId(runId)
                .type(type)
                .name(file.getFileName().toString())
                .path(path)
                .sizeBytes(size)
                .environmentName(environment)
                .suiteName(suiteName)
                .createdAt(DateTimeFormatter.ISO_INSTANT.format(modified.atOffset(ZoneOffset.UTC)))
                .build();
    }

    private String suiteName(TestRun run) {
        if (!StringUtils.hasText(run.getSuiteId())) {
            return run.getRunId();
        }
        return testSuiteRepository.findBySuiteCode(run.getSuiteId())
                .or(() -> testSuiteRepository.findBySuiteId(run.getSuiteId()))
                .map(TestSuite::getSuiteName)
                .filter(StringUtils::hasText)
                .orElse(run.getSuiteId());
    }

    private String folderToType(String folder, String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (folder.contains("screenshot") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")) {
            return "screenshot";
        }
        if (folder.contains("video") || lower.endsWith(".webm") || lower.endsWith(".mp4")) {
            return "video";
        }
        if (folder.contains("har") || lower.endsWith(".har")) {
            return "har";
        }
        if (folder.contains("log") || lower.endsWith(".json") || lower.endsWith(".log") || lower.endsWith(".txt")) {
            return "log";
        }
        return null;
    }

    private String normalizeType(String type) {
        if (!StringUtils.hasText(type) || "all".equalsIgnoreCase(type)) {
            return null;
        }
        String lower = type.toLowerCase(Locale.ROOT);
        if (lower.startsWith("screen")) {
            return "screenshot";
        }
        if (lower.startsWith("vid")) {
            return "video";
        }
        if (lower.startsWith("har")) {
            return "har";
        }
        return "log";
    }
}
