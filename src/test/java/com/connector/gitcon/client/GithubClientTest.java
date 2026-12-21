package com.connector.gitcon.client;

import com.connector.gitcon.config.GithubConfig;
import com.connector.gitcon.config.WebClientConfig;
import com.connector.gitcon.dto.response.CommitResponse;
import com.connector.gitcon.dto.response.IssueResponse;
import com.connector.gitcon.dto.response.PageResponse;
import com.connector.gitcon.dto.response.RepoResponse;
import com.connector.gitcon.exception.GithubApiException;
import com.connector.gitcon.support.FakeGithub;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GithubClientTest {

    private static final String REPOS = "/user/repos";
    private static final String ISSUES = "/repos/octo/demo/issues";
    private static final String COMMITS = "/repos/octo/demo/commits";

    private final FakeGithub github = new FakeGithub();
    private GithubClient client;

    @BeforeEach
    void setUp() {
        GithubConfig config = new GithubConfig();
        config.setBaseUrl(github.url());
        client = new GithubClient(new WebClientConfig().webClient(config));
    }

    @AfterEach
    void tearDown() {
        github.stop();
    }

    @Test
    void repositoriesFromAllPagesAreReturnedOnce() {
        github.replyPage(REPOS, 1, json(0, 100, this::repo), true);
        github.replyPage(REPOS, 2, json(99, 200, this::repo), true);
        github.replyPage(REPOS, 3, json(200, 250, this::repo), false);

        assertThat(client.getUserRepositories("token"))
                .extracting(RepoResponse::getName)
                .hasSize(250)
                .doesNotHaveDuplicates()
                .startsWith("repo-0")
                .endsWith("repo-249");
    }

    @Test
    void aFailingPageFailsTheWholeList() {
        github.replyPage(REPOS, 1, json(0, 100, this::repo), true);
        github.replyPageError(REPOS, 2, 500, "");

        assertThatThrownBy(() -> client.getUserRepositories("token")).isInstanceOf(GithubApiException.class);
    }

    @Test
    void pullRequestsAreLeftOutWithoutStoppingThePaging() {
        github.replyPage(ISSUES, 1, json(0, 100, i -> issue(i, true)), true);
        github.replyPage(ISSUES, 2, json(100, 103, i -> issue(i, false)), false);

        PageResponse<IssueResponse> issues = client.getRepoIssues("octo", "demo", "token");

        assertThat(issues.items()).hasSize(3);
        assertThat(issues.hasMore()).isFalse();
    }

    @Test
    void issuesStopAfterTenPagesAndSayThereIsMore() {
        for (int page = 1; page <= 11; page++) {
            int start = page * 100;
            github.replyPage(ISSUES, page, json(start, start + 100, i -> issue(i, false)), true);
        }

        PageResponse<IssueResponse> issues = client.getRepoIssues("octo", "demo", "token");

        assertThat(issues.items()).hasSize(1000);
        assertThat(issues.hasMore()).isTrue();
        assertThat(github.requests()).hasSize(10);
    }

    @Test
    void commitsReturnOnePageAndWhetherThereIsMore() {
        github.replyPage(COMMITS, 1, json(0, 1, this::commit), true);
        github.replyPage(COMMITS, 2, json(1, 2, this::commit), false);

        PageResponse<CommitResponse> first = client.getRepoCommits("octo", "demo", 1, "token");
        PageResponse<CommitResponse> second = client.getRepoCommits("octo", "demo", 2, "token");

        assertThat(first.items()).extracting(CommitResponse::getSha).containsExactly("sha-0");
        assertThat(first.hasMore()).isTrue();
        assertThat(second.items()).extracting(CommitResponse::getSha).containsExactly("sha-1");
        assertThat(second.hasMore()).isFalse();
    }

    @Test
    void emptyRepositoryHasNoCommitsButOtherErrorsStillFail() {
        github.replyPageError(COMMITS, 1, 409, "{\"message\":\"Git Repository is empty.\"}");

        assertThat(client.getRepoCommits("octo", "demo", 1, "token").items()).isEmpty();
        assertThatThrownBy(() -> client.getRepoCommits("octo", "missing", 1, "token"))
                .isInstanceOf(GithubApiException.class);
    }

    private String json(int from, int to, IntFunction<String> item) {
        return IntStream.range(from, to).mapToObj(item).collect(Collectors.joining(",", "[", "]"));
    }

    private String repo(int i) {
        return "{\"name\":\"repo-%d\",\"full_name\":\"octo/repo-%d\"}".formatted(i, i);
    }

    private String issue(int i, boolean pullRequest) {
        return "{\"id\":%d,\"title\":\"issue\"%s}".formatted(i, pullRequest ? ",\"pull_request\":{}" : "");
    }

    private String commit(int i) {
        return "{\"sha\":\"sha-%d\",\"commit\":{\"message\":\"m\",\"author\":{\"name\":\"a\"}}}".formatted(i);
    }
}