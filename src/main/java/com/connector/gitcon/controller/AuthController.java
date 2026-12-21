package com.connector.gitcon.controller;

import com.connector.gitcon.dto.response.AuthResponse;
import com.connector.gitcon.dto.request.ChangePasswordRequest;
import com.connector.gitcon.dto.request.LoginRequest;
import com.connector.gitcon.dto.request.RegisterRequest;
import com.connector.gitcon.service.AuthService;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "APIs for user registration and authentication")
public class AuthController {

        private final AuthService authService;

        @PostMapping("/register")
        @Operation(summary = "Register a new user", description = "Creates a new Gitcon user and returns a JWT token")
        @ApiResponses({
                        @ApiResponse(responseCode = "200", description = "User registered successfully", content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))),
                        @ApiResponse(responseCode = "409", description = "Username already exists", content = @Content)
        })
        public ResponseEntity<AuthResponse> register(
                        @Valid @RequestBody RegisterRequest request) {

                String token = authService.register(
                                request.getUsername(),
                                request.getPassword());

                return ResponseEntity.ok(
                                new AuthResponse(token, request.getUsername()));

        }

        @PostMapping("/login")
        @Operation(summary = "Login", description = "Authenticates an existing user and returns a JWT token")
        @ApiResponses({
                        @ApiResponse(responseCode = "200", description = "Login successful", content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthResponse.class))),
                        @ApiResponse(responseCode = "401", description = "Invalid username or password", content = @Content)
        })
        public ResponseEntity<AuthResponse> login(
                        @Valid @RequestBody LoginRequest request) {

                String token = authService.login(
                                request.getUsername(),
                                request.getPassword());

                return ResponseEntity.ok(
                                new AuthResponse(token, request.getUsername()));
        }

        @PostMapping("/change-password")
        @Operation(summary = "Change password", description = "Changes the password of the currently authenticated user")
        @ApiResponses({
                        @ApiResponse(responseCode = "200", description = "Password changed successfully"),
                        @ApiResponse(responseCode = "400", description = "Current password is incorrect"),
                        @ApiResponse(responseCode = "401", description = "Authentication required")
        })
        @SecurityRequirement(name = "bearerAuth")
        public ResponseEntity<Void> changePassword(
                        @Valid @RequestBody ChangePasswordRequest request,
                        Authentication authentication) {
                Integer userId = (Integer) authentication.getPrincipal();

                authService.changePassword(
                                userId,
                                request.getCurrentPassword(),
                                request.getNewPassword());

                return ResponseEntity.ok().build();
        }
}