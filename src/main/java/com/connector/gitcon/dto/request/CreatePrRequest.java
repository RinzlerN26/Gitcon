package com.connector.gitcon.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreatePrRequest {

    @NotBlank(message = "Title is required")
    @Size(max = 256, message = "Title must be at most 256 characters")
    private String title;

    @NotBlank(message = "Head branch is required")
    private String head;

    @NotBlank(message = "Base branch is required")
    private String base;

    private String body;
}
