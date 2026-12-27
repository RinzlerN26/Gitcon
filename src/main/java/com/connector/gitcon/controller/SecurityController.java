package com.connector.gitcon.controller;

import com.connector.gitcon.dto.request.SecretsDetectionRequest;
import com.connector.gitcon.dto.response.ScanStartedResponse;
import com.connector.gitcon.service.ScanLauncherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

@Slf4j
@RestController
@RequestMapping("/api/security")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Security", description = "Security scanning APIs")
public class SecurityController {

        private final ScanLauncherService scanLauncherService;

        @PostMapping("/scans")
        @Operation(summary = "Start a scan", description = "Starts a background secrets or dependency scan of a commit and returns its scan ID. Use the scan ID to get progress and results.")
        @ApiResponses({
                        @ApiResponse(responseCode = "202", description = "Scan started"),
                        @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
                        @ApiResponse(responseCode = "404", description = "GitHub credential not found", content = @Content),
                        @ApiResponse(responseCode = "503", description = "Too many scans are running", content = @Content)
        })
        public ResponseEntity<ScanStartedResponse> startScan(
                        @Valid @RequestBody SecretsDetectionRequest request,
                        Authentication authentication) {
                Integer userId = (Integer) authentication.getPrincipal();
                log.info(
                                "Received {} scan request for {}/{} commit {}",
                                request.getScanType(),
                                request.getOwner(),
                                request.getRepository(),
                                request.getCommitHash());

                return ResponseEntity.accepted()
                                .body(scanLauncherService.startScan(request, userId));
        }
}
