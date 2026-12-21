package com.connector.gitcon.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.connector.gitcon.enums.ScannerType;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SecretsDetectionRequest {
    @NotNull(message = "Owner is required")
    @Pattern(regexp = ValidationPatterns.GITHUB_NAME, message = "Owner is not a valid GitHub name")
    private String owner;

    @NotNull(message = "Repository is required")
    @Pattern(regexp = ValidationPatterns.GITHUB_NAME, message = "Repository is not a valid GitHub name")
    private String repository;

    @NotNull(message = "Commit hash is required")
    @Pattern(regexp = "^[0-9a-fA-F]{7,64}$", message = "Commit hash must be 7 to 64 hexadecimal characters")
    private String commitHash;

    @NotNull(message = "Scan type is required")
    private ScannerType scanType;
}
