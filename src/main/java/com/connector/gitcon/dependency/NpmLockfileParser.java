package com.connector.gitcon.dependency;

import com.connector.gitcon.dto.response.SkippedFile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class NpmLockfileParser {

    private static final String ECOSYSTEM = "npm";
    private static final String PACKAGES_FOLDER = "node_modules/";

    private final ObjectMapper objectMapper;

    public ParsedDependencyFile parse(String fileName, String content) {

        JsonNode root;
        try {
            root = objectMapper.readTree(content);
        } catch (JsonProcessingException e) {
            return unreadable(fileName, "File is not valid JSON");
        }

        JsonNode packages = root.path("packages");
        if (!packages.isObject()) {
            return unreadable(fileName, "Old lockfile format, update it with npm 7 or newer");
        }

        String folder = fileName.substring(0, fileName.lastIndexOf('/') + 1);
        Map<String, Dependency> dependencies = new LinkedHashMap<>();
        Set<String> projectFolders = new HashSet<>();
        List<SkippedFile> skippedFiles = new ArrayList<>();

        for (Map.Entry<String, JsonNode> entry : packages.properties()) {
            String path = entry.getKey();
            JsonNode details = entry.getValue();
            int nameStart = path.lastIndexOf(PACKAGES_FOLDER);

            if (nameStart < 0) {
                projectFolders.add(path.isEmpty() ? folder : folder + path + "/");
                continue;
            }

            if (details.path("link").asBoolean()) {
                continue;
            }

            String name = details.path("name").asText(path.substring(nameStart + PACKAGES_FOLDER.length()));
            String version = details.path("version").asText("");

            if (version.isBlank()) {
                skippedFiles.add(new SkippedFile(fileName, "No version found for " + name));
                continue;
            }

            dependencies.merge(
                    name + "@" + version,
                    new Dependency(ECOSYSTEM, name, version, details.path("dev").asBoolean(), fileName),
                    (first, second) -> first.devOnly() ? second : first);
        }

        return new ParsedDependencyFile(List.copyOf(dependencies.values()), projectFolders, skippedFiles);
    }

    private ParsedDependencyFile unreadable(String fileName, String reason) {
        return new ParsedDependencyFile(List.of(), Set.of(), List.of(new SkippedFile(fileName, reason)));
    }
}