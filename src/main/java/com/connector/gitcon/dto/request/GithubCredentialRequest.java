package com.connector.gitcon.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class GithubCredentialRequest {

    @NotBlank(message = "GitHub username is required")
    @Size(max = 39, message = "GitHub username must be at most 39 characters")
    @Schema(description = "GitHub username", example = "octocat")
    private String githubUsername;

    @NotBlank(message = "GitHub access token is required")
    @Schema(description = "GitHub personal access token", example = "ghp_1234••••••••••••••••••••••••••••••••")
    private String accessToken;
}
