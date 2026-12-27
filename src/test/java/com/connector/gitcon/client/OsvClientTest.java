package com.connector.gitcon.client;

import com.connector.gitcon.client.OsvClient.VulnerabilityRef;
import com.connector.gitcon.dependency.Dependency;
import com.connector.gitcon.exception.VulnerabilityDatabaseException;
import com.connector.gitcon.support.FakeGithub;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OsvClientTest {

    private static final String BATCH = "/v1/querybatch";
    private static final Dependency FIRST = new Dependency("npm", "first", "1.0.0", false, "package-lock.json");
    private static final Dependency SECOND = new Dependency("npm", "second", "2.0.0", false, "package-lock.json");

    private final FakeGithub osv = new FakeGithub();
    private final OsvClient client = new OsvClient(
            osv.url(), Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofMillis(10));

    @AfterEach
    void tearDown() {
        osv.stop();
    }

    @Test
    void nextPageIsAddedToTheRightPackage() {
        osv.replyOnce(BATCH, 200, """
                {"results": [{"vulns": [{"id": "A", "modified": "1"}]},
                             {"vulns": [{"id": "B", "modified": "1"}], "next_page_token": "page-2"}]}
                """);
        osv.replyOnce(BATCH, 200, """
                {"results": [{"vulns": [{"id": "C", "modified": "1"}]}]}
                """);

        assertThat(client.findVulnerabilities(List.of(FIRST, SECOND))).isEqualTo(Map.of(
                FIRST, Set.of(new VulnerabilityRef("A", "1")),
                SECOND, Set.of(new VulnerabilityRef("B", "1"), new VulnerabilityRef("C", "1"))));

        assertThat(osv.requestBodies()).hasSize(2);
        assertThat(osv.requestBodies().get(1)).contains("page-2", "second").doesNotContain("first");
    }

    @ParameterizedTest
    @ValueSource(ints = { 429, 503 })
    void temporaryErrorIsRetried(int status) {
        osv.replyOnce(BATCH, status, "{}");
        osv.reply(BATCH, 200, "{\"results\": [{}]}");

        assertThat(client.findVulnerabilities(List.of(FIRST))).isEmpty();
        assertThat(osv.requests()).hasSize(2);
    }

    @Test
    void lastingErrorFailsAfterTwoRetries() {
        osv.reply(BATCH, 500, "{}");

        assertFails();
        assertThat(osv.requests()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(strings = { "{}", "{\"results\": []}", "{\"results\": [{}, {}]}", "" })
    void incompleteAnswerIsNeverTreatedAsClean(String answer) {
        osv.reply(BATCH, 200, answer);

        assertFails();
    }

    private void assertFails() {
        assertThatThrownBy(() -> client.findVulnerabilities(List.of(FIRST)))
                .isInstanceOf(VulnerabilityDatabaseException.class);
    }
}
