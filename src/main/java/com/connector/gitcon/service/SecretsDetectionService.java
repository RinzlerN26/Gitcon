package com.connector.gitcon.service;

import com.connector.gitcon.client.GithubClient;
import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.dto.response.GithubCommitResponse;
import com.connector.gitcon.dto.response.ScanSummary;
import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.dto.response.SecretFinding;
import com.connector.gitcon.dto.response.SecretsDetectionResponse;
import com.connector.gitcon.dto.response.SkippedFile;
import com.connector.gitcon.entity.ScanFinding;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.exception.CustomServiceException;
import com.connector.gitcon.repository.UserRepository;
import com.connector.gitcon.scanner.SecurityScanner;
import com.connector.gitcon.scanner.SecurityScannerFactory;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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

        public SecretsDetectionResponse scanForSecrets(SecretsDetectionRequest request, Integer userId) {
                User user = userRepository.findById(userId)
                                .orElseThrow(() -> new CustomServiceException(HttpStatus.NOT_FOUND, "User not found"));

                String scanId = securityScanService.startScan(
                                request.getScanType(),
                                request.getOwner(),
                                request.getRepository(),
                                request.getCommitHash(),
                                user);

                try {
                        log.info("Starting secrets scan for commit: {}", request.getCommitHash());
                        String token = githubCredentialService.getDecryptedToken(userId);
                        GithubCommitResponse commit = githubClient.getCommitDetails(
                                        request.getOwner(),
                                        request.getRepository(),
                                        request.getCommitHash(), token);

                        List<SecretFinding> allFindings = new ArrayList<>();

                        List<String> riskLevels = new ArrayList<>();

                        SecurityScanner scanner = scannerFactory.getScanner(request.getScanType());

                        if (commit.getFiles() == null || commit.getFiles().isEmpty()) {
                                securityScanService.completeScan(
                                                scanId,
                                                new ArrayList<>(),
                                                new ArrayList<>());

                                return SecretsDetectionResponse.builder()
                                                .author(commit.getCommit().getAuthor().getName())
                                                .secretsFound(false)
                                                .findings(new ArrayList<>())
                                                .skippedFiles(new ArrayList<>())
                                                .riskLevel("LOW")
                                                .timestamp(LocalDateTime.now().format(DateTimeFormatter.ISO_DATE_TIME))
                                                .scanId(scanId)
                                                .build();
                        }

                        List<SkippedFile> skippedFiles = new ArrayList<>();

                        if (commit.getFiles().size() >= GITHUB_COMMIT_FILE_LIMIT) {
                                skippedFiles.add(new SkippedFile(
                                                "(more files)",
                                                "Commit has 300 or more files, only the first 300 were scanned"));
                        }

                        for (GithubCommitResponse.ChangedFile file : commit.getFiles()) {
                                ScannableContent content = commitContentService.getScannableContent(file, token);
                                if (content.isSkipped()) {
                                        skippedFiles.add(new SkippedFile(
                                                        content.getFileName(),
                                                        content.getSkipReason()));
                                        continue;
                                }
                                if (content.getContent().isBlank()) {
                                        continue;
                                }
                                ScanSummary summary = scanner.scan(content);

                                allFindings.addAll(summary.getFindings());

                                riskLevels.add(summary.getRiskLevel());
                        }

                        String overallRisk = allFindings.isEmpty() && !skippedFiles.isEmpty()
                                        ? "UNKNOWN"
                                        : calculateOverallRisk(riskLevels);

                        SecretsDetectionResponse response = SecretsDetectionResponse.builder()
                                        .fileName("")
                                        .author(
                                                        commit.getCommit()
                                                                        .getAuthor()
                                                                        .getName())
                                        .secretsFound(!allFindings.isEmpty())
                                        .findings(allFindings)
                                        .skippedFiles(skippedFiles)
                                        .riskLevel(overallRisk)
                                        .timestamp(
                                                        LocalDateTime.now()
                                                                        .format(
                                                                                        DateTimeFormatter.ISO_DATE_TIME))
                                        .scanId(scanId)
                                        .build();

                        List<ScanFinding> findings = allFindings.stream()
                                        .map(this::mapSecretFinding)
                                        .toList();

                        securityScanService.completeScan(
                                        scanId,
                                        findings,
                                        skippedFiles);

                        return response;
                } catch (Exception e) {
                        log.error("Scan {} failed", scanId, e);
                        securityScanService.failScan(scanId);
                        throw e;
                }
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
