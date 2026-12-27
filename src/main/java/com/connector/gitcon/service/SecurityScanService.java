package com.connector.gitcon.service;

import com.connector.gitcon.dto.response.ScanHistoryResponse;
import com.connector.gitcon.dto.response.ScanResultResponse;
import com.connector.gitcon.dto.response.SecretFinding;
import com.connector.gitcon.dto.response.SkippedFile;
import com.connector.gitcon.dto.response.VulnerabilityFinding;
import com.connector.gitcon.entity.ScanFinding;
import com.connector.gitcon.entity.SecurityScan;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.enums.ScanStatus;
import com.connector.gitcon.enums.ScannerType;
import com.connector.gitcon.exception.CustomServiceException;
import com.connector.gitcon.repository.SecurityScanRepository;
import com.connector.gitcon.repository.UserRepository;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SecurityScanService {

    private final SecurityScanRepository securityScanRepository;

    private final UserRepository userRepository;

    @PostConstruct
    void failInterruptedScans() {

        int count = securityScanRepository.changeStatus(
                ScanStatus.RUNNING,
                ScanStatus.FAILED,
                LocalDateTime.now(),
                "Server restarted before the scan finished, please scan again");

        if (count > 0) {
            log.warn("Marked {} interrupted scans as failed", count);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String startScan(
            ScannerType scanType,
            String owner,
            String repository,
            String commitHash,
            User user) {

        String scanId = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now();

        SecurityScan scan = SecurityScan.builder()
                .scanId(scanId)
                .user(user)
                .scanType(scanType)
                .owner(owner)
                .repository(repository)
                .commitHash(commitHash)
                .status(ScanStatus.RUNNING)
                .startedAt(now)
                .totalFindings(0)
                .createdAt(now)
                .build();

        securityScanRepository.save(scan);

        return scanId;
    }

    public void updateProgress(String scanId, int scannedFiles, int totalFiles) {
        securityScanRepository.updateProgress(scanId, scannedFiles, totalFiles);
    }

    @Transactional
    public void deleteScan(String scanId) {
        securityScanRepository.findByScanId(scanId).ifPresent(securityScanRepository::delete);
    }

    @Transactional
    public void completeScan(
            String scanId,
            String author,
            String riskLevel,
            List<ScanFinding> findings,
            List<SkippedFile> skippedFiles) {

        SecurityScan scan = securityScanRepository
                .findByScanId(scanId)
                .orElseThrow(() -> new CustomServiceException(HttpStatus.NOT_FOUND,
                        "Scan not found: " + scanId));

        for (ScanFinding finding : findings) {
            finding.setScan(scan);
            scan.getFindings().add(finding);
        }

        scan.setStatus(ScanStatus.COMPLETED);
        scan.setCompletedAt(LocalDateTime.now());
        scan.setTotalFindings(findings.size());
        scan.setSkippedFiles(skippedFiles);
        scan.setAuthor(author);
        scan.setRiskLevel(riskLevel);

        securityScanRepository.save(scan);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failScan(String scanId, String errorMessage) {

        securityScanRepository
                .findByScanId(scanId)
                .ifPresent(scan -> {
                    scan.setStatus(ScanStatus.FAILED);
                    scan.setErrorMessage(errorMessage);
                    scan.setCompletedAt(LocalDateTime.now());

                    securityScanRepository.save(scan);
                });
    }

    @Transactional(readOnly = true)
    public List<ScanHistoryResponse> getUserScanHistory(Integer userId) {

        return securityScanRepository
                .findByUser_IdOrderByCreatedAtDesc(userId)
                .stream()
                .map(scan -> ScanHistoryResponse.builder()
                        .scanId(scan.getScanId())
                        .scanType(scan.getScanType().name())
                        .owner(scan.getOwner())
                        .repository(scan.getRepository())
                        .commitHash(scan.getCommitHash())
                        .status(scan.getStatus().name())
                        .totalFindings(scan.getTotalFindings())
                        .startedAt(scan.getStartedAt())
                        .completedAt(scan.getCompletedAt())
                        .createdAt(scan.getCreatedAt())
                        .skippedFiles(scan.getSkippedFiles() == null ? List.of() : scan.getSkippedFiles())
                        .build())
                .toList();
    }

    @Transactional(readOnly = true)
    public ScanResultResponse getScanResult(String scanId, Integer userId) {

        SecurityScan scan = securityScanRepository
                .findByScanIdAndUser_Id(scanId, userId)
                .orElseThrow(() -> new CustomServiceException(HttpStatus.NOT_FOUND, "Scan not found"));

        boolean secretsScan = scan.getScanType() == ScannerType.SECRETS;
        List<ScanFinding> findings = scan.getFindings();

        return ScanResultResponse.builder()
                .scanId(scan.getScanId())
                .scanType(scan.getScanType().name())
                .owner(scan.getOwner())
                .repository(scan.getRepository())
                .commitHash(scan.getCommitHash())
                .status(scan.getStatus().name())
                .totalFiles(scan.getTotalFiles())
                .scannedFiles(scan.getScannedFiles())
                .author(scan.getAuthor())
                .riskLevel(scan.getRiskLevel())
                .secretsFound(secretsScan && scan.getTotalFindings() > 0)
                .findings(secretsScan ? findings.stream().map(this::mapFinding).toList() : List.of())
                .vulnerabilities(secretsScan ? List.of() : findings.stream().map(this::mapVulnerability).toList())
                .skippedFiles(scan.getSkippedFiles() == null ? List.of() : scan.getSkippedFiles())
                .errorMessage(scan.getErrorMessage())
                .startedAt(scan.getStartedAt())
                .completedAt(scan.getCompletedAt())
                .build();
    }

    private SecretFinding mapFinding(ScanFinding finding) {
        return new SecretFinding(
                finding.getFileName(),
                finding.getTitle(),
                finding.getSeverity(),
                finding.getDescription(),
                finding.getLineContext(),
                finding.getLineNumber(),
                finding.getConfidence());
    }

    private VulnerabilityFinding mapVulnerability(ScanFinding finding) {
        Map<String, Object> details = finding.getMetadata();
        String vulnerabilityId = (String) details.get("vulnerabilityId");

        return new VulnerabilityFinding(
                finding.getFileName(),
                finding.getTitle(),
                (String) details.get("installedVersion"),
                (String) details.get("fixedVersion"),
                finding.getSeverity(),
                finding.getDescription(),
                vulnerabilityId,
                (String) details.get("cveId"),
                "https://osv.dev/vulnerability/" + vulnerabilityId,
                Boolean.TRUE.equals(details.get("devOnly")));
    }

    public long getUserScanCount(Integer userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomServiceException(HttpStatus.NOT_FOUND, "User not found: " + userId));

        return securityScanRepository.countByUser(user);
    }
}