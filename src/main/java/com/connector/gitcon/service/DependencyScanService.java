package com.connector.gitcon.service;

import com.connector.gitcon.client.GithubClient;
import com.connector.gitcon.client.OsvClient;
import com.connector.gitcon.client.OsvClient.VulnerabilityRef;
import com.connector.gitcon.dependency.Dependency;
import com.connector.gitcon.dependency.MavenDependencyResolver;
import com.connector.gitcon.dependency.MavenPom;
import com.connector.gitcon.dependency.MavenPomParser;
import com.connector.gitcon.dependency.NpmLockfileParser;
import com.connector.gitcon.dependency.OsvVulnerability;
import com.connector.gitcon.dependency.ParsedDependencyFile;
import com.connector.gitcon.dependency.RepositoryPom;
import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.dto.response.GithubCommitResponse;
import com.connector.gitcon.dto.response.GithubTreeResponse;
import com.connector.gitcon.dto.response.SkippedFile;
import com.connector.gitcon.entity.ScanFinding;
import com.connector.gitcon.enums.ScannerType;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DependencyScanService implements ScanRunner {

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024;
    private static final String CONTENT_NOT_AVAILABLE = "Content not available, or larger than 10 MB";
    private static final List<String> SEVERITIES = List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN");
    private static final Set<String> NPM_LOCKFILES = Set.of("package-lock.json", "npm-shrinkwrap.json");
    private static final Set<String> OTHER_NODE_LOCKFILES = Set.of("yarn.lock", "pnpm-lock.yaml", "bun.lock");
    private static final Set<String> UNSUPPORTED_FILES = Set.of(
            "build.gradle", "build.gradle.kts",
            "requirements.txt", "poetry.lock", "pipfile.lock", "uv.lock",
            "go.mod", "cargo.lock", "composer.lock", "gemfile.lock", "packages.lock.json");

    private final GithubClient githubClient;
    private final OsvClient osvClient;
    private final NpmLockfileParser npmLockfileParser;
    private final MavenDependencyResolver mavenDependencyResolver;
    private final ParallelFileScanner parallelFileScanner;

    @Override
    public ScannerType getScannerType() {
        return ScannerType.DEPENDENCIES;
    }

    @Override
    public ScanOutcome run(SecretsDetectionRequest request, String token, ScanProgress progress) throws Exception {

        GithubCommitResponse commit = githubClient.getCommitDetails(
                request.getOwner(),
                request.getRepository(),
                request.getCommitHash(), token);

        GithubTreeResponse tree = githubClient.getTree(
                request.getOwner(),
                request.getRepository(),
                commit.getSha(), token);

        List<GithubTreeResponse.Entry> files = tree.tree().stream()
                .filter(entry -> "blob".equals(entry.type()))
                .filter(entry -> !("/" + entry.path()).contains("/node_modules/"))
                .toList();

        List<GithubTreeResponse.Entry> lockfiles = files.stream()
                .filter(file -> NPM_LOCKFILES.contains(nameOf(file.path())))
                .toList();

        List<GithubTreeResponse.Entry> pomFiles = files.stream()
                .filter(file -> "pom.xml".equals(nameOf(file.path())))
                .toList();

        int totalFiles = lockfiles.size() + pomFiles.size();
        progress.update(0, totalFiles);

        List<ParsedDependencyFile> parsedFiles = new ArrayList<>(parallelFileScanner.scanAll(
                lockfiles,
                file -> parseLockfile(file, token),
                parsed -> {
                }));
        parsedFiles.addAll(resolvePoms(pomFiles, token));

        List<SkippedFile> skippedFiles = findSkippedFiles(tree, files, parsedFiles);

        List<Dependency> dependencies = parsedFiles.stream()
                .flatMap(file -> file.dependencies().stream())
                .toList();

        List<ScanFinding> findings = findVulnerabilities(dependencies);

        progress.update(totalFiles, totalFiles);

        return new ScanOutcome(
                commit.getCommit().getAuthor().getName(),
                overallRisk(findings, skippedFiles),
                findings,
                skippedFiles);
    }

    private ParsedDependencyFile parseLockfile(GithubTreeResponse.Entry file, String token) {

        String content = download(file, token);

        return content == null
                ? new ParsedDependencyFile(
                        List.of(), Set.of(), List.of(new SkippedFile(file.path(), CONTENT_NOT_AVAILABLE)))
                : npmLockfileParser.parse(file.path(), content);
    }

    private List<ParsedDependencyFile> resolvePoms(List<GithubTreeResponse.Entry> pomFiles, String token)
            throws InterruptedException {

        List<RepositoryPom> poms = parallelFileScanner.scanAll(
                pomFiles,
                file -> readPom(file, token),
                read -> {
                });

        return parallelFileScanner.scanAll(
                List.of(poms),
                mavenDependencyResolver::resolve,
                resolved -> {
                }).getFirst();
    }

    private RepositoryPom readPom(GithubTreeResponse.Entry file, String token) {

        String content = download(file, token);
        if (content == null) {
            return new RepositoryPom(file.path(), null, CONTENT_NOT_AVAILABLE);
        }

        MavenPom pom = MavenPomParser.parse(content);
        return new RepositoryPom(file.path(), pom, pom == null ? "File is not a valid pom.xml" : null);
    }

    private String download(GithubTreeResponse.Entry file, String token) {

        boolean tooLarge = file.size() != null && file.size() > MAX_FILE_SIZE;
        return tooLarge ? null : githubClient.downloadFile(file.url(), token);
    }

    private List<SkippedFile> findSkippedFiles(
            GithubTreeResponse tree,
            List<GithubTreeResponse.Entry> files,
            List<ParsedDependencyFile> parsedFiles) {

        List<SkippedFile> skippedFiles = new ArrayList<>();
        Set<String> coveredFolders = new HashSet<>();

        for (ParsedDependencyFile parsed : parsedFiles) {
            skippedFiles.addAll(parsed.skippedFiles());
            coveredFolders.addAll(parsed.projectFolders());
        }

        for (GithubTreeResponse.Entry file : files) {
            String name = nameOf(file.path());

            if (OTHER_NODE_LOCKFILES.contains(name) || UNSUPPORTED_FILES.contains(name)) {
                skippedFiles.add(new SkippedFile(file.path(), "This file type is not supported yet"));
            } else if ("package.json".equals(name) && !coveredFolders.contains(folderOf(file.path()))) {
                skippedFiles.add(new SkippedFile(file.path(), "Not covered by a readable package-lock.json"));
            }
        }

        if (Boolean.TRUE.equals(tree.truncated())) {
            skippedFiles.add(new SkippedFile(
                    "(more files)",
                    "Repository is too large, some folders were not checked"));
        }

        if (parsedFiles.isEmpty() && skippedFiles.isEmpty()) {
            skippedFiles.add(new SkippedFile(
                    "(no dependency files)",
                    "No supported dependency file was found in this commit"));
        }

        return skippedFiles;
    }

    private List<ScanFinding> findVulnerabilities(List<Dependency> dependencies) throws InterruptedException {

        Map<Dependency, Set<VulnerabilityRef>> refs = osvClient.findVulnerabilities(dependencies);

        List<VulnerabilityRef> uniqueRefs = refs.values().stream()
                .flatMap(Set::stream)
                .distinct()
                .toList();

        List<OsvVulnerability> details = parallelFileScanner.scanAll(
                uniqueRefs,
                osvClient::getVulnerability,
                loaded -> {
                });

        Map<VulnerabilityRef, OsvVulnerability> detailsByRef = new HashMap<>();
        for (int i = 0; i < uniqueRefs.size(); i++) {
            detailsByRef.put(uniqueRefs.get(i), details.get(i));
        }

        List<ScanFinding> findings = new ArrayList<>();
        refs.forEach((dependency, dependencyRefs) -> dependencyRefs.forEach(
                ref -> findings.add(mapFinding(dependency, detailsByRef.get(ref)))));

        findings.sort(Comparator
                .comparingInt((ScanFinding finding) -> SEVERITIES.indexOf(finding.getSeverity()))
                .thenComparing(ScanFinding::getTitle));

        return findings;
    }

    private ScanFinding mapFinding(Dependency dependency, OsvVulnerability vulnerability) {

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("ecosystem", dependency.ecosystem());
        metadata.put("installedVersion", dependency.version());
        metadata.put("fixedVersion", vulnerability.fixedVersionFor(dependency));
        metadata.put("vulnerabilityId", vulnerability.id());
        metadata.put("cveId", vulnerability.cveId());
        metadata.put("devOnly", dependency.devOnly());

        return ScanFinding.builder()
                .findingType("DEPENDENCY")
                .severity(vulnerability.severityLevel())
                .title(dependency.name())
                .description(vulnerability.summary())
                .fileName(dependency.fileName())
                .metadata(metadata)
                .build();
    }

    private String overallRisk(List<ScanFinding> findings, List<SkippedFile> skippedFiles) {

        if (!findings.isEmpty()) {
            return findings.getFirst().getSeverity();
        }

        return skippedFiles.isEmpty() ? "LOW" : "UNKNOWN";
    }

    private String nameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1).toLowerCase();
    }

    private String folderOf(String path) {
        return path.substring(0, path.lastIndexOf('/') + 1);
    }
}