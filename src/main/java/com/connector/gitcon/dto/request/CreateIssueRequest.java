package com.connector.gitcon.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateIssueRequest {

    @NotNull(message = "Owner is required")
    @Pattern(regexp = ValidationPatterns.GITHUB_NAME, message = "Owner is not a valid GitHub name")
    private String owner;

    @NotNull(message = "Repository is required")
    @Pattern(regexp = ValidationPatterns.GITHUB_NAME, message = "Repository is not a valid GitHub name")
    private String repo;

    @NotBlank(message = "Title is required")
    @Size(max = 256, message = "Title must be at most 256 characters")
    private String title;

    private String body;
}