package com.connector.gitcon.service;

import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.dto.response.ScanStartedResponse;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.exception.AiAnalysisException;
import com.connector.gitcon.exception.CustomServiceException;
import com.connector.gitcon.exception.GithubApiException;
import com.connector.gitcon.exception.UpstreamTimeoutException;
import com.connector.gitcon.exception.VulnerabilityDatabaseException;
import com.connector.gitcon.repository.UserRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScanLauncherService {

    private final List<ScanRunner> scanRunners;
    private final SecurityScanService securityScanService;
    private final GithubCredentialService githubCredentialService;
    private final UserRepository userRepository;
    private final ThreadPoolTaskExecutor scanExecutor;

    public ScanStartedResponse startScan(SecretsDetectionRequest request, Integer userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomServiceException(HttpStatus.NOT_FOUND, "User not found"));

        String token = githubCredentialService.getDecryptedToken(userId);

        ScanRunner runner = scanRunners.stream()
                .filter(candidate -> candidate.getScannerType() == request.getScanType())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unsupported scan type: " + request.getScanType()));

        String scanId = securityScanService.startScan(
                request.getScanType(),
                request.getOwner(),
                request.getRepository(),
                request.getCommitHash(),
                user);

        try {
            scanExecutor.execute(() -> runScan(scanId, runner, request, token));
        } catch (TaskRejectedException e) {
            securityScanService.deleteScan(scanId);
            throw new CustomServiceException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Too many scans are running, please try again in a minute");
        }

        return new ScanStartedResponse(scanId);
    }

    private void runScan(String scanId, ScanRunner runner, SecretsDetectionRequest request, String token) {
        try {
            log.info("Starting {} scan for commit: {}", request.getScanType(), request.getCommitHash());

            ScanOutcome outcome = runner.run(
                    request,
                    token,
                    (scanned, total) -> securityScanService.updateProgress(scanId, scanned, total));

            securityScanService.completeScan(
                    scanId,
                    outcome.author(),
                    outcome.riskLevel(),
                    outcome.findings(),
                    outcome.skippedFiles());
        } catch (Exception e) {
            log.error("Scan {} failed", scanId, e);
            securityScanService.failScan(scanId, errorMessageFor(e));
        }
    }

    private String errorMessageFor(Exception e) {

        if (e instanceof GithubApiException) {
            return "GitHub request failed. Check that the commit exists and your token can access it.";
        }

        if (e instanceof AiAnalysisException
                || e instanceof VulnerabilityDatabaseException
                || e instanceof UpstreamTimeoutException
                || e instanceof CustomServiceException) {
            return e.getMessage();
        }

        return "Something went wrong, please try again";
    }
}