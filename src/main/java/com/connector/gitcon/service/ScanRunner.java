package com.connector.gitcon.service;

import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.enums.ScannerType;

public interface ScanRunner {

    ScannerType getScannerType();

    ScanOutcome run(SecretsDetectionRequest request, String token, ScanProgress progress) throws Exception;

    interface ScanProgress {
        void update(int scannedFiles, int totalFiles);
    }
}