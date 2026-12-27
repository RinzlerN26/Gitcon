package com.connector.gitcon.client;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.connector.gitcon.dto.request.CreateIssueRequest;
import com.connector.gitcon.dto.request.CreatePrRequest;
import com.connector.gitcon.dto.response.CommitResponse;
import com.connector.gitcon.dto.response.GithubCommitResponse;
import com.connector.gitcon.dto.response.GithubFileContentResponse;
import com.connector.gitcon.dto.response.GithubIssueResponse;
import com.connector.gitcon.dto.response.GithubPullRequestResponse;
import com.connector.gitcon.dto.response.GithubTreeResponse;
import com.connector.gitcon.dto.response.IssueResponse;
import com.connector.gitcon.dto.response.PageResponse;
import com.connector.gitcon.dto.response.PrResponse;
import com.connector.gitcon.dto.response.RepoResponse;
import com.connector.gitcon.exception.GithubApiException;
import com.connector.gitcon.exception.UpstreamTimeoutException;
import io.netty.channel.ConnectTimeoutException;

@Component
@RequiredArgsConstructor
public class GithubClient {

        private static final int PAGE_SIZE = 100;
        private static final int MAX_ISSUE_PAGES = 10;

        private final WebClient webClient;

        @Value("${github.call-timeout}")
        private Duration callTimeout = Duration.ofSeconds(30);

        public List<RepoResponse> getUserRepositories(String token) {

                List<RepoResponse> repositories = new ArrayList<>();
                PageResponse<RepoResponse> result;
                int page = 1;

                do {
                        result = fetchPage("/user/repos", page++, RepoResponse.class, token);
                        repositories.addAll(result.items());
                } while (result.hasMore());

                return repositories.stream().distinct().toList();
        }

        public IssueResponse createIssue(String owner, String repo, CreateIssueRequest request, String token) {

                return webClient
                                .post()
                                .uri("/repos/{owner}/{repo}/issues", owner, repo)
                                .headers(headers -> headers.setBearerAuth(token))
                                .bodyValue(request)
                                .retrieve()
                                .onStatus(
                                                status -> status.isError(),
                                                response -> response.bodyToMono(String.class)
                                                                .map(body -> new GithubApiException(
                                                                                "GitHub API Error: " + body)))
                                .bodyToMono(IssueResponse.class)
                                .transform(this::withTimeLimit)
                                .block();
        }

        public PageResponse<IssueResponse> getRepoIssues(String owner, String repo, String token) {

                List<IssueResponse> issues = new ArrayList<>();
                PageResponse<GithubIssueResponse> result;
                int page = 1;

                do {
                        result = fetchPage("/repos/{owner}/{repo}/issues", page++, GithubIssueResponse.class, token,
                                        owner, repo);

                        result.items().stream()
                                        .filter(issue -> issue.getPullRequest() == null)
                                        .map(this::mapIssue)
                                        .forEach(issues::add);
                } while (result.hasMore() && page <= MAX_ISSUE_PAGES);

                return new PageResponse<>(issues.stream().distinct().toList(), result.hasMore());
        }

        public PageResponse<CommitResponse> getRepoCommits(String owner, String repo, int page, String token) {

                try {
                        PageResponse<GithubCommitResponse> result = fetchPage("/repos/{owner}/{repo}/commits", page,
                                        GithubCommitResponse.class, token, owner, repo);

                        return new PageResponse<>(
                                        result.items().stream().map(this::mapCommit).toList(),
                                        result.hasMore());
                } catch (GithubApiException e) {
                        if (e.getMessage().contains("Git Repository is empty")) {
                                return new PageResponse<>(List.of(), false);
                        }
                        throw e;
                }
        }

        private <T> PageResponse<T> fetchPage(
                        String path,
                        int page,
                        Class<T> itemType,
                        String token,
                        Object... pathVariables) {

                ResponseEntity<List<T>> response = webClient.get()
                                .uri(uriBuilder -> uriBuilder
                                                .path(path)
                                                .queryParam("per_page", PAGE_SIZE)
                                                .queryParam("page", page)
                                                .build(pathVariables))
                                .headers(headers -> headers.setBearerAuth(token))
                                .retrieve()
                                .onStatus(
                                                status -> status.isError(),
                                                clientResponse -> clientResponse.bodyToMono(String.class)
                                                                .defaultIfEmpty("")
                                                                .map(body -> new GithubApiException(
                                                                                "GitHub API Error: " + body)))
                                .toEntityList(itemType)
                                .transform(this::withTimeLimit)
                                .block();

                boolean hasMore = response.getHeaders()
                                .getOrEmpty(HttpHeaders.LINK)
                                .stream()
                                .anyMatch(link -> link.contains("rel=\"next\""));

                return new PageResponse<>(response.getBody(), hasMore);
        }

        public PrResponse createPullRequest(String owner, String repo, CreatePrRequest request, String token) {
                return webClient.post()
                                .uri("/repos/{owner}/{repo}/pulls", owner, repo)
                                .headers(headers -> headers.setBearerAuth(token))
                                .bodyValue(request)
                                .retrieve()
                                .onStatus(
                                                status -> status.isError(),
                                                response -> response.bodyToMono(String.class)
                                                                .map(body -> new GithubApiException(
                                                                                "GitHub API Error: " + body)))
                                .bodyToMono(GithubPullRequestResponse.class)
                                .map(this::mapPullRequest)
                                .transform(this::withTimeLimit)
                                .block();
        }

        public GithubCommitResponse getCommitDetails(
                        String owner,
                        String repo,
                        String sha,
                        String token) {

                return webClient
                                .get()
                                .uri("/repos/{owner}/{repo}/commits/{sha}", owner, repo, sha)
                                .headers(headers -> headers.setBearerAuth(token))
                                .retrieve()
                                .onStatus(
                                                status -> status.isError(),
                                                response -> response.bodyToMono(String.class)
                                                                .map(body -> new GithubApiException(
                                                                                "GitHub API Error: " + body)))
                                .bodyToMono(GithubCommitResponse.class)
                                .transform(this::withTimeLimit)
                                .block();
        }

        public GithubTreeResponse getTree(
                        String owner,
                        String repo,
                        String sha,
                        String token) {

                return webClient
                                .get()
                                .uri("/repos/{owner}/{repo}/git/trees/{sha}?recursive=1", owner, repo, sha)
                                .headers(headers -> headers.setBearerAuth(token))
                                .retrieve()
                                .onStatus(
                                                status -> status.isError(),
                                                response -> response.bodyToMono(String.class)
                                                                .map(body -> new GithubApiException(
                                                                                "GitHub API Error: " + body)))
                                .bodyToMono(GithubTreeResponse.class)
                                .transform(this::withTimeLimit)
                                .block();
        }

        public String downloadFile(String contentsUrl, String token) {

                GithubFileContentResponse response = webClient
                                .get()
                                .uri(URI.create(contentsUrl))
                                .headers(headers -> headers.setBearerAuth(token))
                                .retrieve()
                                .onStatus(
                                                status -> status.isError(),
                                                clientResponse -> clientResponse.bodyToMono(String.class)
                                                                .map(body -> new GithubApiException(
                                                                                "GitHub API Error: " + body)))
                                .bodyToMono(GithubFileContentResponse.class)
                                .transform(this::withTimeLimit)
                                .block();

                if (response == null
                                || response.getContent() == null
                                || "none".equals(response.getEncoding())) {
                        return null;
                }

                byte[] decoded = Base64.getDecoder()
                                .decode(response.getContent().replace("\n", ""));

                return new String(decoded);
        }

        private <T> Mono<T> withTimeLimit(Mono<T> call) {
                return call
                                .timeout(callTimeout)
                                .onErrorMap(this::isTimeout, e -> new UpstreamTimeoutException(
                                                "GitHub did not respond in time, please try again"));
        }

        private boolean isTimeout(Throwable error) {
                return error instanceof TimeoutException
                                || error.getCause() instanceof ConnectTimeoutException;
        }

        private IssueResponse mapIssue(GithubIssueResponse res) {
                IssueResponse dto = new IssueResponse();
                dto.setId(res.getId());
                dto.setTitle(res.getTitle());
                dto.setState(res.getState());
                dto.setHtmlUrl(res.getHtmlUrl());
                return dto;
        }

        private CommitResponse mapCommit(GithubCommitResponse res) {
                CommitResponse dto = new CommitResponse();
                dto.setSha(res.getSha());
                dto.setMessage(res.getCommit().getMessage());
                dto.setAuthorName(res.getCommit().getAuthor().getName());
                dto.setHtmlUrl(res.getHtmlUrl());
                return dto;
        }

        private PrResponse mapPullRequest(GithubPullRequestResponse res) {
                PrResponse dto = new PrResponse();
                dto.setId(res.getId());
                dto.setTitle(res.getTitle());
                dto.setState(res.getState());
                dto.setHtmlUrl(res.getHtmlUrl());
                return dto;
        }
}