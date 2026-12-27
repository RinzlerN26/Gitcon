package com.connector.gitcon.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class ScanResultResponse {

    private String scanId;
    private String scanType;
    private String owner;
    private String repository;
    private String commitHash;
    private String status;
    private Integer totalFiles;
    private int scannedFiles;
    private String author;
    private String riskLevel;
    private boolean secretsFound;
    private List<SecretFinding> findings;
    private List<VulnerabilityFinding> vulnerabilities;
    private List<SkippedFile> skippedFiles;
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
}