package com.connector.gitcon;

import com.connector.gitcon.client.GeminiClient;
import com.connector.gitcon.dto.request.GithubCredentialRequest;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.repository.UserRepository;
import com.connector.gitcon.service.GithubCredentialService;
import com.connector.gitcon.service.JwtService;
import com.connector.gitcon.support.FakeGithub;
import com.connector.gitcon.support.TestPostgres;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.UUID;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
abstract class AbstractIntegrationTest {

    protected static final String PASSWORD = "correct-password";

    protected static final FakeGithub github = new FakeGithub();

    @MockitoBean
    protected GeminiClient geminiClient;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private GithubCredentialService githubCredentialService;

    @LocalServerPort
    private int port;

    protected WebTestClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestPostgres::defaultUrl);
        registry.add("spring.datasource.username", TestPostgres::username);
        registry.add("spring.datasource.password", TestPostgres::password);
        registry.add("github.base-url", github::url);
        registry.add("osv.base-url", github::url);
        registry.add("osv.retry-delay", () -> "10ms");
        registry.add("maven-central.base-url", github::url);
        registry.add("maven-central.retry-delay", () -> "10ms");
    }

    @BeforeEach
    void prepare() {
        github.reset();
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(30))
                .build();
    }

    protected String uniqueUsername() {
        return "user-" + UUID.randomUUID().toString().substring(0, 12);
    }

    protected User createUser(String password) {
        return userRepository.save(User.builder()
                .username(uniqueUsername())
                .password(passwordEncoder.encode(password))
                .build());
    }

    protected User createUserWithGithub() {
        User user = createUser(PASSWORD);

        GithubCredentialRequest request = new GithubCredentialRequest();
        request.setGithubUsername("octocat");
        request.setAccessToken("github-test-token");
        githubCredentialService.saveCredential(user.getId(), request);

        return user;
    }

    protected String tokenOf(User user) {
        return jwtService.generateToken(user.getId(), user.getUsername());
    }

    protected WebTestClient.ResponseSpec post(String path, String token, Object body) {
        return client.post()
                .uri(path)
                .headers(headers -> {
                    if (token != null) {
                        headers.setBearerAuth(token);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }

    protected WebTestClient.ResponseSpec get(String path, String token) {
        return client.get()
                .uri(path)
                .headers(headers -> headers.setBearerAuth(token))
                .exchange();
    }
}