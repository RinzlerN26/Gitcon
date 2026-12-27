package com.connector.gitcon;

import com.connector.gitcon.dto.response.ScanStartedResponse;
import com.connector.gitcon.entity.User;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;

import static org.awaitility.Awaitility.await;

class DependencyScanIntegrationTest extends AbstractIntegrationTest {

    private static final String SHA = "abcdef1";
    private static final String BATCH = "/v1/querybatch";

    private static final String LOCKFILE = """
            {"packages": {"": {"name": "demo"}, "node_modules/lodash": {"version": "4.17.20", "dev": true}}}
            """;

    private User user;

    @BeforeEach
    void prepareCommit() {
        user = createUserWithGithub();
        github.reply("/repos/octo/demo/commits/" + SHA, 200, """
                {"sha": "%s", "commit": {"message": "demo", "author": {"name": "Octo"}}, "files": []}
                """.formatted(SHA));
    }

    @Test
    void vulnerablePackageIsReportedWithItsFixAndHighestRiskFirst() {
        repositoryHas(false, "package.json", "package-lock.json");
        fileContains("package-lock.json", LOCKFILE);
        github.reply(BATCH, 200, """
                {"results": [{"vulns": [{"id": "GHSA-low", "modified": "1"}, {"id": "GHSA-high", "modified": "1"}]}]}
                """);
        github.reply("/v1/vulns/GHSA-low", 200, """
                {"id": "GHSA-low", "summary": "Small problem", "database_specific": {"severity": "LOW"}}
                """);
        github.reply("/v1/vulns/GHSA-high", 200, """
                {"id": "GHSA-high", "summary": "Command injection", "aliases": ["CVE-2021-23337"],
                 "database_specific": {"severity": "HIGH"},
                 "affected": [{"package": {"ecosystem": "npm", "name": "lodash"},
                               "ranges": [{"type": "SEMVER", "events": [{"introduced": "0"}, {"fixed": "4.17.21"}]}]}]}
                """);

        scan()
                .jsonPath("$.status").isEqualTo("COMPLETED")
                .jsonPath("$.scanType").isEqualTo("DEPENDENCIES")
                .jsonPath("$.riskLevel").isEqualTo("HIGH")
                .jsonPath("$.secretsFound").isEqualTo(false)
                .jsonPath("$.findings.length()").isEqualTo(0)
                .jsonPath("$.skippedFiles.length()").isEqualTo(0)
                .jsonPath("$.vulnerabilities.length()").isEqualTo(2)
                .jsonPath("$.vulnerabilities[0].fileName").isEqualTo("package-lock.json")
                .jsonPath("$.vulnerabilities[0].packageName").isEqualTo("lodash")
                .jsonPath("$.vulnerabilities[0].installedVersion").isEqualTo("4.17.20")
                .jsonPath("$.vulnerabilities[0].fixedVersion").isEqualTo("4.17.21")
                .jsonPath("$.vulnerabilities[0].severity").isEqualTo("HIGH")
                .jsonPath("$.vulnerabilities[0].cveId").isEqualTo("CVE-2021-23337")
                .jsonPath("$.vulnerabilities[0].url").isEqualTo("https://osv.dev/vulnerability/GHSA-high")
                .jsonPath("$.vulnerabilities[0].devOnly").isEqualTo(true)
                .jsonPath("$.vulnerabilities[1].vulnerabilityId").isEqualTo("GHSA-low")
                .jsonPath("$.vulnerabilities[1].fixedVersion").isEmpty();
    }

    @Test
    void projectWithoutKnownVulnerabilitiesIsLowRisk() {
        repositoryHas(false, "package.json", "package-lock.json");
        fileContains("package-lock.json", LOCKFILE);
        github.reply(BATCH, 200, "{\"results\": [{}]}");

        expectCompleted("LOW")
                .jsonPath("$.vulnerabilities.length()").isEqualTo(0)
                .jsonPath("$.skippedFiles.length()").isEqualTo(0);
    }

    @Test
    void filesThatCannotBeCheckedMakeTheScanIncomplete() {
        repositoryHas(true, "package.json", "api/requirements.txt", "node_modules/a/package.json");

        expectCompleted("UNKNOWN")
                .jsonPath("$.skippedFiles.length()").isEqualTo(3)
                .jsonPath("$.skippedFiles[0].fileName").isEqualTo("package.json")
                .jsonPath("$.skippedFiles[1].fileName").isEqualTo("api/requirements.txt")
                .jsonPath("$.skippedFiles[2].fileName").isEqualTo("(more files)");
    }

    @Test
    void repositoryWithoutDependencyFilesIsNotCalledClean() {
        repositoryHas(false, "README.md");

        expectCompleted("UNKNOWN")
                .jsonPath("$.skippedFiles[0].fileName").isEqualTo("(no dependency files)");
    }

    @Test
    void osvFailureIsNeverReportedAsClean() {
        repositoryHas(false, "package-lock.json");
        fileContains("package-lock.json", LOCKFILE);
        github.reply(BATCH, 500, "{}");

        expectFailed("Vulnerability database request failed, scan could not be completed");
    }

    @Test
    void mavenCentralFailureIsNeverReportedAsClean() {
        repositoryHas(false, "pom.xml");
        fileContains("pom.xml", """
                <project>
                  <parent><groupId>org.demo</groupId><artifactId>parent</artifactId><version>1.0</version></parent>
                  <artifactId>app</artifactId>
                </project>
                """);
        github.reply("/org/demo/parent/1.0/parent-1.0.pom", 500, "");

        expectFailed("Maven Central request failed, scan could not be completed");
    }

    
    private WebTestClient.BodyContentSpec expectCompleted(String riskLevel) {
        return scan()
                .jsonPath("$.status").isEqualTo("COMPLETED")
                .jsonPath("$.riskLevel").isEqualTo(riskLevel);
    }

    private void expectFailed(String message) {
        scan()
                .jsonPath("$.status").isEqualTo("FAILED")
                .jsonPath("$.riskLevel").isEmpty()
                .jsonPath("$.errorMessage").isEqualTo(message);
    }

    private void repositoryHas(boolean truncated, String... paths) {
        String entries = Arrays.stream(paths)
                .map(path -> """
                        {"path": "%s", "type": "blob", "size": 100, "url": "%s/blobs/%s"}
                        """.formatted(path, github.url(), path))
                .collect(Collectors.joining(","));

        github.reply("/repos/octo/demo/git/trees/" + SHA + "?recursive=1", 200,
                "{\"tree\": [" + entries + "], \"truncated\": " + truncated + "}");
    }

    private void fileContains(String path, String content) {
        github.reply("/blobs/" + path, 200, """
                {"encoding": "base64", "content": "%s"}
                """.formatted(Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8))));
    }

    private WebTestClient.BodyContentSpec scan() {
        String scanId = post("/api/security/scans", tokenOf(user), Map.of(
                "owner", "octo", "repository", "demo", "commitHash", SHA, "scanType", "DEPENDENCIES"))
                .expectStatus().isAccepted()
                .expectBody(ScanStartedResponse.class)
                .returnResult().getResponseBody().scanId();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(
                () -> scanResult(scanId).jsonPath("$.completedAt").isNotEmpty());

        return scanResult(scanId);
    }

    private WebTestClient.BodyContentSpec scanResult(String scanId) {
        return get("/api/security/scans/" + scanId, tokenOf(user)).expectStatus().isOk().expectBody();
    }
}