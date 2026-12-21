package com.connector.gitcon.dto.request;

import com.connector.gitcon.enums.ScannerType;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestValidationTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private static final String THREE_BYTES = "\u0928";

    @Test
    void usernameRules() {
        for (String valid : new String[] { "abc", "a".repeat(30), "a.b_c-9" }) {
            assertThat(errors(register(valid, "password"))).as(valid).isZero();
        }
        for (String invalid : new String[] { null, "", "ab", "a".repeat(31), "a b c", THREE_BYTES.repeat(5) }) {
            assertThat(errors(register(invalid, "password"))).as(invalid).isPositive();
        }
    }

    @Test
    void newPasswordRules() {
        for (String valid : new String[] { "p".repeat(8), "p".repeat(64), THREE_BYTES.repeat(24) }) {
            assertThat(errors(register("someone", valid))).as(valid).isZero();
            assertThat(errors(changePassword("old", valid))).as(valid).isZero();
        }
        for (String invalid : new String[] { null, "p".repeat(7), "p".repeat(65), " ".repeat(10),
                THREE_BYTES.repeat(25) }) {
            assertThat(errors(register("someone", invalid))).as(invalid).isPositive();
            assertThat(errors(changePassword("old", invalid))).as(invalid).isPositive();
        }
    }

    @Test
    void existingPasswordsOnlyHaveToBePresent() {
        for (String existing : new String[] { "abc", "p".repeat(200) }) {
            assertThat(errors(login(existing))).isZero();
            assertThat(errors(changePassword(existing, "password"))).isZero();
        }
        assertThat(errors(login(" "))).isPositive();
        assertThat(errors(changePassword("", "password"))).isPositive();
    }

    @Test
    void scanTargetRules() {
        for (String hash : new String[] { "abcdef1", "AB12".repeat(16) }) {
            assertThat(errors(scan("octo", "my.repo_1", hash))).as(hash).isZero();
        }
        for (String hash : new String[] { null, "abcdef", "a".repeat(65), "zzzzzzz" }) {
            assertThat(errors(scan("octo", "demo", hash))).as(hash).isPositive();
        }
        for (String name : new String[] { null, "", ".", "..", "a/b", "a?b" }) {
            assertThat(errors(scan(name, "demo", "abcdef1"))).as(name).isPositive();
            assertThat(errors(scan("octo", name, "abcdef1"))).as(name).isPositive();
        }
    }

    @Test
    void githubRequestRules() {
        assertThat(errors(credential("g".repeat(39), "token"))).isZero();
        assertThat(errors(credential("g".repeat(40), "token"))).isPositive();
        assertThat(errors(credential("octocat", " "))).isPositive();

        assertThat(errors(issue("t".repeat(256)))).isZero();
        assertThat(errors(issue("t".repeat(257)))).isPositive();
        assertThat(errors(issue(" "))).isPositive();

        assertThat(errors(new CreatePrRequest())).isPositive();
    }

    private int errors(Object request) {
        return VALIDATOR.validate(request).size();
    }

    private RegisterRequest register(String username, String password) {
        RegisterRequest request = new RegisterRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }

    private LoginRequest login(String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername("someone");
        request.setPassword(password);
        return request;
    }

    private ChangePasswordRequest changePassword(String currentPassword, String newPassword) {
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword(currentPassword);
        request.setNewPassword(newPassword);
        return request;
    }

    private SecretsDetectionRequest scan(String owner, String repository, String commitHash) {
        return new SecretsDetectionRequest(owner, repository, commitHash, ScannerType.SECRETS);
    }

    private GithubCredentialRequest credential(String username, String token) {
        GithubCredentialRequest request = new GithubCredentialRequest();
        request.setGithubUsername(username);
        request.setAccessToken(token);
        return request;
    }

    private CreateIssueRequest issue(String title) {
        CreateIssueRequest request = new CreateIssueRequest();
        request.setOwner("octo");
        request.setRepo("demo");
        request.setTitle(title);
        return request;
    }
}