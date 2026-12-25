package com.connector.gitcon.service;

import com.connector.gitcon.client.GithubClient;
import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.dto.response.GithubCommitResponse;
import com.connector.gitcon.dto.response.ScanStartedResponse;
import com.connector.gitcon.dto.response.ScanSummary;
import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.dto.response.SecretFinding;
import com.connector.gitcon.dto.response.SkippedFile;
import com.connector.gitcon.entity.ScanFinding;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.exception.AiAnalysisException;
import com.connector.gitcon.exception.CustomServiceException;
import com.connector.gitcon.exception.GithubApiException;
import com.connector.gitcon.exception.UpstreamTimeoutException;
import com.connector.gitcon.repository.UserRepository;
import com.connector.gitcon.scanner.SecurityScanner;
import com.connector.gitcon.scanner.SecurityScannerFactory;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SecretsDetectionService {

        private static final int GITHUB_COMMIT_FILE_LIMIT = 300;

        private final SecurityScannerFactory scannerFactory;
        private final SecurityScanService securityScanService;
        private final GithubCredentialService githubCredentialService;
        private final UserRepository userRepository;
        private final GithubClient githubClient;

        private final CommitContentService commitContentService;
        private final ParallelFileScanner parallelFileScanner;
        private final ThreadPoolTaskExecutor scanExecutor;

        private record FileResult(ScanSummary summary, SkippedFile skippedFile) {
        }

        public ScanStartedResponse startScan(SecretsDetectionRequest request, Integer userId) {
                User user = userRepository.findById(userId)
                                .orElseThrow(() -> new CustomServiceException(HttpStatus.NOT_FOUND, "User not found"));

                String token = githubCredentialService.getDecryptedToken(userId);

                String scanId = securityScanService.startScan(
                                request.getScanType(),
                                request.getOwner(),
                                request.getRepository(),
                                request.getCommitHash(),
                                user);

                try {
                        scanExecutor.execute(() -> runScan(scanId, request, token));
                } catch (TaskRejectedException e) {
                        securityScanService.deleteScan(scanId);
                        throw new CustomServiceException(HttpStatus.SERVICE_UNAVAILABLE,
                                        "Too many scans are running, please try again in a minute");
                }

                return new ScanStartedResponse(scanId);
        }

        private void runScan(String scanId, SecretsDetectionRequest request, String token) {
                try {
                        log.info("Starting secrets scan for commit: {}", request.getCommitHash());

                        GithubCommitResponse commit = githubClient.getCommitDetails(
                                        request.getOwner(),
                                        request.getRepository(),
                                        request.getCommitHash(), token);

                        List<GithubCommitResponse.ChangedFile> files = commit.getFiles() == null
                                        ? List.of()
                                        : commit.getFiles();

                        securityScanService.updateProgress(scanId, 0, files.size());

                        SecurityScanner scanner = scannerFactory.getScanner(request.getScanType());

                        List<FileResult> results = parallelFileScanner.scanAll(
                                        files,
                                        file -> scanFile(file, scanner, token),
                                        scanned -> securityScanService.updateProgress(scanId, scanned, files.size()));

                        saveResult(scanId, commit.getCommit().getAuthor().getName(), results);
                } catch (Exception e) {
                        log.error("Scan {} failed", scanId, e);
                        securityScanService.failScan(scanId, errorMessageFor(e));
                }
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

        private void saveResult(String scanId, String author, List<FileResult> results) {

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

                securityScanService.completeScan(scanId, author, overallRisk, findings, skippedFiles);
        }

        private String errorMessageFor(Exception e) {

                if (e instanceof GithubApiException) {
                        return "GitHub request failed. Check that the commit exists and your token can access it.";
                }

                if (e instanceof AiAnalysisException
                                || e instanceof UpstreamTimeoutException
                                || e instanceof CustomServiceException) {
                        return e.getMessage();
                }

                return "Something went wrong, please try again";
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
