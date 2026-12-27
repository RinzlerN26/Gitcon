package com.connector.gitcon.dependency;

import com.connector.gitcon.dto.response.SkippedFile;

import java.util.List;
import java.util.Set;

public record ParsedDependencyFile(
        List<Dependency> dependencies,
        Set<String> projectFolders,
        List<SkippedFile> skippedFiles) {
}