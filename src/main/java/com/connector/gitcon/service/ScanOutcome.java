package com.connector.gitcon.service;

import com.connector.gitcon.dto.response.SkippedFile;
import com.connector.gitcon.entity.ScanFinding;

import java.util.List;

public record ScanOutcome(
        String author,
        String riskLevel,
        List<ScanFinding> findings,
        List<SkippedFile> skippedFiles) {
}