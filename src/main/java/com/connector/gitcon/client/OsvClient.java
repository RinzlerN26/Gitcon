package com.connector.gitcon.client;

import com.connector.gitcon.dependency.Dependency;
import com.connector.gitcon.dependency.OsvVulnerability;
import com.connector.gitcon.exception.UpstreamTimeoutException;
import com.connector.gitcon.exception.VulnerabilityDatabaseException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.netty.channel.ChannelOption;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;

@Component
public class OsvClient {

    private static final int BATCH_SIZE = 500;
    private static final int MAX_PAGES = 20;
    private static final int CACHE_SIZE = 1000;

    private final WebClient webClient;
    private final Duration callTimeout;
    private final Duration retryDelay;

    private final Map<VulnerabilityRef, OsvVulnerability> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<VulnerabilityRef, OsvVulnerability> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    public record VulnerabilityRef(String id, String modified) {
    }

    private record PackageRef(String ecosystem, String name) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Query(
            @JsonProperty("package") PackageRef packageRef,
            String version,
            @JsonProperty("page_token") String pageToken) {
    }

    private record BatchRequest(List<Query> queries) {
    }

    private record BatchResult(
            List<VulnerabilityRef> vulns,
            @JsonProperty("next_page_token") String nextPageToken) {
    }

    private record BatchResponse(List<BatchResult> results) {
    }

    private record PendingQuery(Dependency dependency, String pageToken) {
    }

    public OsvClient(
            @Value("${osv.base-url}") String baseUrl,
            @Value("${osv.connect-timeout}") Duration connectTimeout,
            @Value("${osv.call-timeout}") Duration callTimeout,
            @Value("${osv.retry-delay}") Duration retryDelay) {

        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) connectTimeout.toMillis());

        this.webClient = WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .baseUrl(baseUrl)
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(16 * 1024 * 1024))
                .build();
        this.callTimeout = callTimeout;
        this.retryDelay = retryDelay;
    }

    public Map<Dependency, Set<VulnerabilityRef>> findVulnerabilities(List<Dependency> dependencies) {

        Map<Dependency, Set<VulnerabilityRef>> found = new LinkedHashMap<>();

        for (int start = 0; start < dependencies.size(); start += BATCH_SIZE) {
            List<PendingQuery> pending = dependencies
                    .subList(start, Math.min(start + BATCH_SIZE, dependencies.size()))
                    .stream()
                    .map(dependency -> new PendingQuery(dependency, null))
                    .toList();

            for (int page = 0; !pending.isEmpty(); page++) {
                if (page == MAX_PAGES) {
                    throw unusableAnswer();
                }
                pending = runBatch(pending, found);
            }
        }

        return found;
    }

    public OsvVulnerability getVulnerability(VulnerabilityRef ref) {

        OsvVulnerability cached = cache.get(ref);
        if (cached != null) {
            return cached;
        }

        OsvVulnerability vulnerability = call(webClient
                .get()
                .uri("/v1/vulns/{id}", ref.id())
                .retrieve()
                .bodyToMono(OsvVulnerability.class));

        if (vulnerability.id() == null) {
            throw unusableAnswer();
        }

        cache.put(ref, vulnerability);
        return vulnerability;
    }

    private List<PendingQuery> runBatch(
            List<PendingQuery> pending,
            Map<Dependency, Set<VulnerabilityRef>> found) {

        List<Query> queries = pending.stream()
                .map(item -> new Query(
                        new PackageRef(item.dependency().ecosystem(), item.dependency().name()),
                        item.dependency().version(),
                        item.pageToken()))
                .toList();

        List<BatchResult> results = call(webClient
                .post()
                .uri("/v1/querybatch")
                .bodyValue(new BatchRequest(queries))
                .retrieve()
                .bodyToMono(BatchResponse.class))
                .results();

        if (results == null || results.size() != pending.size()) {
            throw unusableAnswer();
        }

        List<PendingQuery> nextPages = new ArrayList<>();

        for (int i = 0; i < results.size(); i++) {
            BatchResult result = results.get(i);
            Dependency dependency = pending.get(i).dependency();

            if (result.vulns() != null && !result.vulns().isEmpty()) {
                found.computeIfAbsent(dependency, key -> new LinkedHashSet<>()).addAll(result.vulns());
            }
            if (result.nextPageToken() != null && !result.nextPageToken().isEmpty()) {
                nextPages.add(new PendingQuery(dependency, result.nextPageToken()));
            }
        }

        return nextPages;
    }

    private <T> T call(Mono<T> request) {
        return request
                .timeout(callTimeout)
                .retryWhen(TemporaryErrorRetry.withDelay(retryDelay))
                .onErrorMap(TimeoutException.class, e -> new UpstreamTimeoutException(
                        "Vulnerability database did not respond in time, please try again"))
                .onErrorMap(e -> !(e instanceof UpstreamTimeoutException), e -> new VulnerabilityDatabaseException(
                        "Vulnerability database request failed, scan could not be completed", e))
                .blockOptional()
                .orElseThrow(this::unusableAnswer);
    }

    private VulnerabilityDatabaseException unusableAnswer() {
        return new VulnerabilityDatabaseException(
                "Vulnerability database returned an invalid response, scan could not be completed", null);
    }
}