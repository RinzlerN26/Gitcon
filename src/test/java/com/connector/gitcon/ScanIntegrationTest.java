package com.connector.gitcon;

import com.connector.gitcon.dto.response.ScanStartedResponse;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.exception.AiAnalysisException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.awaitility.Awaitility.await;
import java.time.Duration;

class ScanIntegrationTest extends AbstractIntegrationTest {

        private static final String SHA = "abcdef1";
        private static final String COMMIT_PATH = "/repos/octo/demo/commits/" + SHA;

        private static final String CLEAN = """
                        {"secretsFound": false, "riskLevel": "LOW", "findings": []}
                        """;

        private static final String TEXT_FILE = """
                        {"filename": "app.py", "status": "modified",
                         "patch": "@@ -1,1 +10,2 @@\\n import os\\n+password = 'hunter2'"}
                        """;

        @Test
        void cleanCommitIsReportedAndSavedAsClean() {
                User user = createUserWithGithub();
                githubReturnsCommitWith(TEXT_FILE);
                when(geminiClient.analyzeForSecrets(anyString())).thenReturn(CLEAN);

                scan(user)
                                .jsonPath("$.secretsFound").isEqualTo(false)
                                .jsonPath("$.riskLevel").isEqualTo("LOW");

                history(user)
                                .jsonPath("$.length()").isEqualTo(1)
                                .jsonPath("$[0].status").isEqualTo("COMPLETED")
                                .jsonPath("$[0].skippedFiles.length()").isEqualTo(0);
        }

        @Test
        void foundSecretIsReportedWithItsRealLine() {
                User user = createUserWithGithub();
                githubReturnsCommitWith(TEXT_FILE);
                when(geminiClient.analyzeForSecrets(anyString())).thenReturn("""
                                {"secretsFound": true, "riskLevel": "HIGH", "findings": [{
                                  "secretType": "PASSWORD", "severity": "HIGH", "description": "Hardcoded password",
                                  "lineContext": "password = 'hunter2'", "lineNumber": 1, "confidence": "HIGH"}]}
                                """);

                scan(user).jsonPath("$.secretsFound").isEqualTo(true)
                                .jsonPath("$.riskLevel").isEqualTo("HIGH")
                                .jsonPath("$.findings[0].fileName").isEqualTo("app.py")
                                .jsonPath("$.findings[0].lineNumber").isEqualTo(11);

                history(user).jsonPath("$[0].totalFindings").isEqualTo(1);
        }

        @Test
        void skippedFileMakesTheScanIncompleteInResultAndHistory() {
                User user = createUserWithGithub();
                githubReturnsCommitWith("""
                                {"filename": "tool.exe", "status": "added", "contents_url": "%s/contents/tool.exe"}
                                """.formatted(github.url()));
                github.reply("/contents/tool.exe", 200, """
                                {"encoding": "base64", "content": "TVoAAQ=="}
                                """);

                scan(user).jsonPath("$.riskLevel").isEqualTo("UNKNOWN")
                                .jsonPath("$.skippedFiles[0].fileName").isEqualTo("tool.exe");

                history(user)
                                .jsonPath("$[0].status").isEqualTo("COMPLETED")
                                .jsonPath("$[0].skippedFiles[0].fileName").isEqualTo("tool.exe")
                                .jsonPath("$[0].skippedFiles[0].reason").isEqualTo("Binary file");
        }

        @Test
        void geminiFailureIsNeverReportedAsClean() {
                User user = createUserWithGithub();
                githubReturnsCommitWith(TEXT_FILE);
                when(geminiClient.analyzeForSecrets(anyString()))
                                .thenThrow(new AiAnalysisException("AI analysis failed", new RuntimeException()));

                expectFailedScan(user);
        }

        @ParameterizedTest
        @ValueSource(strings = { "", "Sorry, I cannot help with that.", "{}" })
        void unusableGeminiAnswerIsNeverReportedAsClean(String answer) {
                User user = createUserWithGithub();
                githubReturnsCommitWith(TEXT_FILE);
                when(geminiClient.analyzeForSecrets(anyString())).thenReturn(answer);

                expectFailedScan(user);
        }

        @Test
        void githubFailureIsNeverReportedAsClean() {
                User user = createUserWithGithub();
                github.reply(COMMIT_PATH, 500, "{\"message\":\"Server Error\"}");

                expectFailedScan(user);
        }

        @Test
        void usersSeeOnlyTheirOwnHistory() {
                User owner = createUserWithGithub();
                User other = createUserWithGithub();
                githubReturnsCommitWith(TEXT_FILE);
                when(geminiClient.analyzeForSecrets(anyString())).thenReturn(CLEAN);

                scan(owner);

                history(owner).jsonPath("$.length()").isEqualTo(1);
                history(other).jsonPath("$.length()").isEqualTo(0);
        }

        private void expectFailedScan(User user) {
                scan(user)
                                .jsonPath("$.status").isEqualTo("FAILED")
                                .jsonPath("$.riskLevel").isEmpty()
                                .jsonPath("$.errorMessage").isNotEmpty();

                history(user)
                                .jsonPath("$.length()").isEqualTo(1)
                                .jsonPath("$[0].status").isEqualTo("FAILED");
        }

        private void githubReturnsCommitWith(String fileJson) {
                github.reply(COMMIT_PATH, 200, """
                                {"sha": "%s", "commit": {"message": "demo", "author": {"name": "Octo"}}, "files": [%s]}
                                """.formatted(SHA, fileJson));
        }

        private WebTestClient.BodyContentSpec scan(User user) {
                String scanId = post("/api/security/scan-secrets", tokenOf(user), Map.of(
                                "owner", "octo", "repository", "demo", "commitHash", SHA, "scanType", "SECRETS"))
                                .expectStatus().isAccepted()
                                .expectBody(ScanStartedResponse.class)
                                .returnResult().getResponseBody().scanId();

                await().atMost(Duration.ofSeconds(10)).untilAsserted(
                                () -> scanResult(user, scanId).jsonPath("$.completedAt").isNotEmpty());

                return scanResult(user, scanId);
        }

        private WebTestClient.BodyContentSpec scanResult(User user, String scanId) {
                return get("/api/security/scans/" + scanId, tokenOf(user)).expectStatus().isOk().expectBody();
        }

        private WebTestClient.BodyContentSpec history(User user) {
                return get("/api/security/scans/history", tokenOf(user)).expectStatus().isOk().expectBody();
        }
}