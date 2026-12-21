package com.connector.gitcon;

import com.connector.gitcon.entity.User;
import com.connector.gitcon.service.JwtService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class AuthIntegrationTest extends AbstractIntegrationTest {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Test
    void registeredUserCanLogIn() {
        Map<String, String> body = credentials(uniqueUsername(), PASSWORD);

        post("/api/auth/register", null, body).expectStatus().isOk()
                .expectBody().jsonPath("$.token").isNotEmpty();

        post("/api/auth/login", null, body).expectStatus().isOk()
                .expectBody().jsonPath("$.username").isEqualTo(body.get("username"));
    }

    @Test
    void wrongPasswordIsRejected() {
        User user = createUser(PASSWORD);

        post("/api/auth/login", null, credentials(user.getUsername(), "wrong-password"))
                .expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.message").isEqualTo("Invalid username or password");
    }

    @Test
    void accountsWithOldShortPasswordsCanLogInAndChangeThem() {
        User user = createUser("abc");

        post("/api/auth/login", null, credentials(user.getUsername(), "abc")).expectStatus().isOk();

        post("/api/auth/change-password", tokenOf(user),
                Map.of("currentPassword", "abc", "newPassword", PASSWORD)).expectStatus().isOk();

        post("/api/auth/login", null, credentials(user.getUsername(), PASSWORD)).expectStatus().isOk();
        post("/api/auth/login", null, credentials(user.getUsername(), "abc")).expectStatus().isUnauthorized();
    }

    @Test
    void wrongCurrentPasswordIsABadRequestNotAnExpiredSession() {
        User user = createUser(PASSWORD);

        post("/api/auth/change-password", tokenOf(user),
                Map.of("currentPassword", "wrong-password", "newPassword", "another-password"))
                .expectStatus().isBadRequest();
    }

    @Test
    void expiredInvalidOrMissingTokenGets401() {
        User user = createUser(PASSWORD);
        String expired = new JwtService(jwtSecret, -1000).generateToken(user.getId(), user.getUsername());

        for (String token : List.of(expired, "not-a-token")) {
            get("/api/security/scans/history", token).expectStatus().isUnauthorized()
                    .expectBody().jsonPath("$.message").isEqualTo("Authentication required");
        }

        client.get().uri("/api/security/scans/history").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void simultaneousRegistrationsCreateOneUser() throws Exception {
        Map<String, String> body = credentials(uniqueUsername(), PASSWORD);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        List<Integer> statuses = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return post("/api/auth/register", null, body)
                            .returnResult(String.class).getStatus().value();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
        }

        assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409, 409);
    }

    private Map<String, String> credentials(String username, String password) {
        return Map.of("username", username, "password", password);
    }
}