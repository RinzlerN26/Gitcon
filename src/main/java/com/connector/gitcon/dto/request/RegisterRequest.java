package com.connector.gitcon.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class RegisterRequest {

    @NotNull(message = "Username must be 3 to 30 characters: letters, numbers, dot, underscore or hyphen")
    @Pattern(regexp = "^[A-Za-z0-9._-]{3,30}$", message = "Username must be 3 to 30 characters: letters, numbers, dot, underscore or hyphen")
    @Schema(description = "Unique username", example = "nishant")
    private String username;

    @ValidPassword
    @Schema(description = "User password", example = "StrongPassword123")
    private String password;
}