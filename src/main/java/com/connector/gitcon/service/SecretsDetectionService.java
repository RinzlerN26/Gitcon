package com.connector.gitcon.service;

import com.connector.gitcon.client.GithubClient;
import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.dto.response.GithubCommitResponse;
import com.connector.gitcon.dto.response.ScanSummary;
import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.dto.response.SecretFinding;
import com.connector.gitcon.dto.response.SkippedFile;
import com.connector.gitcon.entity.ScanFinding;
import com.connector.gitcon.enums.ScannerType;
import com.connector.gitcon.scanner.SecurityScanner;
import com.connector.gitcon.scanner.SecurityScannerFactory;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SecretsDetectionService implements ScanRunner {

        private static final int GITHUB_COMMIT_FILE_LIMIT = 300;

        private final SecurityScannerFactory scannerFactory;
        private final GithubClient githubClient;

        private final CommitContentService commitContentService;
        private final ParallelFileScanner parallelFileScanner;

        private record FileResult(ScanSummary summary, SkippedFile skippedFile) {
        }

        @Override
        public ScannerType getScannerType() {
                return ScannerType.SECRETS;
        }

        @Override
        public ScanOutcome run(SecretsDetectionRequest request, String token, ScanProgress progress)
                        throws Exception {

                GithubCommitResponse commit = githubClient.getCommitDetails(
                                request.getOwner(),
                                request.getRepository(),
                                request.getCommitHash(), token);

                List<GithubCommitResponse.ChangedFile> files = commit.getFiles() == null
                                ? List.of()
                                : commit.getFiles();

                progress.update(0, files.size());

                SecurityScanner scanner = scannerFactory.getScanner(request.getScanType());

                List<FileResult> results = parallelFileScanner.scanAll(
                                files,
                                file -> scanFile(file, scanner, token),
                                scanned -> progress.update(scanned, files.size()));

                return createOutcome(commit.getCommit().getAuthor().getName(), results);
        }

        private FileResult scanFile(
                        GithubCommitResponse.ChangedFile file,
                        SecurityScanner scanner,
                        String token) {

                ScannableContent content = commitContentService.getScannableContent(file, token);

                if (content.isSkipped()) {
                        return new FileResult(null, new SkippedFile(content.getFileName(), content.getSkipReason()));
                }

                if (content.getContent().isBlank()) {
                        return new FileResult(null, null);
                }

                return new FileResult(scanner.scan(content), null);
        }

        private ScanOutcome createOutcome(String author, List<FileResult> results) {

                List<ScanFinding> findings = new ArrayList<>();
                List<String> riskLevels = new ArrayList<>();
                List<SkippedFile> skippedFiles = new ArrayList<>();

                if (results.size() >= GITHUB_COMMIT_FILE_LIMIT) {
                        skippedFiles.add(new SkippedFile(
                                        "(more files)",
                                        "Commit has 300 or more files, only the first 300 were scanned"));
                }

                for (FileResult result : results) {
                        if (result.skippedFile() != null) {
                                skippedFiles.add(result.skippedFile());
                        }
                        if (result.summary() != null) {
                                result.summary().getFindings().stream()
                                                .map(this::mapSecretFinding)
                                                .forEach(findings::add);
                                riskLevels.add(result.summary().getRiskLevel());
                        }
                }

                String overallRisk = findings.isEmpty() && !skippedFiles.isEmpty()
                                ? "UNKNOWN"
                                : calculateOverallRisk(riskLevels);

                return new ScanOutcome(author, overallRisk, findings, skippedFiles);
        }

        private String calculateOverallRisk(List<String> riskLevels) {

                if (riskLevels.contains("CRITICAL")) {
                        return "CRITICAL";
                }

                if (riskLevels.contains("HIGH")) {
                        return "HIGH";
                }

                if (riskLevels.contains("MEDIUM")) {
                        return "MEDIUM";
                }

                return "LOW";
        }

        private ScanFinding mapSecretFinding(
                        SecretFinding finding) {

                Map<String, Object> metadata = new HashMap<>();

                metadata.put("secretType", finding.getSecretType());

                return ScanFinding.builder()
                                .findingType("SECRET")
                                .severity(finding.getSeverity())
                                .title(finding.getSecretType())
                                .description(finding.getDescription())
                                .fileName(finding.getFileName())
                                .lineNumber(finding.getLineNumber())
                                .lineContext(finding.getLineContext())
                                .confidence(finding.getConfidence())
                                .metadata(metadata)
                                .build();
        }
}
