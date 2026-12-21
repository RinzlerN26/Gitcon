package com.connector.gitcon;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ErrorHandlingIntegrationTest extends AbstractIntegrationTest {

    @Value("${spring.mvc.log-resolved-exception:}")
    private String logResolvedException;

    @Test
    void invalidFieldsGet400WithAMessagePerField() {
        post("/api/auth/login", null, Map.of()).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.message").isEqualTo("Password is required; Username is required");
    }

    @Test
    void malformedJsonAndUnknownScanTypeGet400() {
        post("/api/auth/login", null, "{not json").expectStatus().isBadRequest();

        post("/api/security/scan-secrets", tokenOf(createUser(PASSWORD)), Map.of(
                "owner", "octo", "repository", "demo", "commitHash", "abcdef1", "scanType", "NOPE"))
                .expectStatus().isBadRequest();
    }

    @Test
    void wrongPathMethodAndContentTypeAreClientErrors() {
        String token = tokenOf(createUser(PASSWORD));

        get("/api/nope", token).expectStatus().isNotFound();
        get("/api/auth/login", token).expectStatus().isEqualTo(405);
        client.post().uri("/api/auth/login").contentType(MediaType.TEXT_PLAIN).bodyValue("x")
                .exchange().expectStatus().isEqualTo(415);
    }

    @Test
    void invalidCommitPageGets400() {
        get("/api/github/octo/demo/commits?page=0", tokenOf(createUserWithGithub()))
                .expectStatus().isBadRequest();
    }

    @Test
    void rejectedSecretsAreNeitherReturnedNorLogged(CapturedOutput output) {
        String secret = "leak-check-" + "x".repeat(80);

        String registerError = post("/api/auth/register", null, Map.of("username", "someone", "password", secret))
                .expectStatus().isBadRequest()
                .expectBody(String.class).returnResult().getResponseBody();
        String credentialError = post("/api/github/credentials", tokenOf(createUser(PASSWORD)),
                Map.of("githubUsername", "g".repeat(40), "accessToken", secret))
                .expectStatus().isBadRequest()
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(registerError).contains("Password must be").doesNotContain("leak-check");
        assertThat(credentialError).doesNotContain("leak-check");
        assertThat(output.getAll()).doesNotContain("leak-check");

        assertThat(logResolvedException).isEqualTo("false");
    }
}