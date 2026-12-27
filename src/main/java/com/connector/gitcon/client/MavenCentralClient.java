package com.connector.gitcon.client;

import com.connector.gitcon.dependency.MavenPom;
import com.connector.gitcon.dependency.MavenPomParser;
import com.connector.gitcon.exception.CustomServiceException;
import com.connector.gitcon.exception.UpstreamTimeoutException;

import io.netty.channel.ChannelOption;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

@Component
public class MavenCentralClient {

    private static final int CACHE_SIZE = 500;
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]*");

    private final WebClient webClient;
    private final Duration callTimeout;
    private final Duration retryDelay;

    private final Map<MavenPom.Coordinates, MavenPom> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<MavenPom.Coordinates, MavenPom> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    public MavenCentralClient(
            @Value("${maven-central.base-url}") String baseUrl,
            @Value("${maven-central.connect-timeout}") Duration connectTimeout,
            @Value("${maven-central.call-timeout}") Duration callTimeout,
            @Value("${maven-central.retry-delay}") Duration retryDelay) {

        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) connectTimeout.toMillis());

        this.webClient = WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .baseUrl(baseUrl)
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(5 * 1024 * 1024))
                .build();
        this.callTimeout = callTimeout;
        this.retryDelay = retryDelay;
    }

    public MavenPom findPom(MavenPom.Coordinates coordinates) {

        MavenPom cached = cache.get(coordinates);
        if (cached != null) {
            return cached;
        }

        if (!isSafe(coordinates.groupId())
                || !isSafe(coordinates.artifactId())
                || !isSafe(coordinates.version())) {
            return null;
        }

        String content = download(coordinates);
        MavenPom pom = content == null ? null : MavenPomParser.parse(content);

        if (pom != null) {
            cache.put(coordinates, pom);
        }
        return pom;
    }

    private String download(MavenPom.Coordinates coordinates) {

        String path = "/" + coordinates.groupId().replace('.', '/')
                + "/" + coordinates.artifactId()
                + "/" + coordinates.version()
                + "/" + coordinates.artifactId() + "-" + coordinates.version() + ".pom";

        return webClient
                .get()
                .uri(path)
                .retrieve()
                .bodyToMono(String.class)
                .timeout(callTimeout)
                .retryWhen(TemporaryErrorRetry.withDelay(retryDelay))
                .onErrorResume(WebClientResponseException.NotFound.class, e -> Mono.empty())
                .onErrorMap(TimeoutException.class, e -> new UpstreamTimeoutException(
                        "Maven Central did not respond in time, please try again"))
                .onErrorMap(e -> !(e instanceof UpstreamTimeoutException), e -> new CustomServiceException(
                        HttpStatus.BAD_GATEWAY,
                        "Maven Central request failed, scan could not be completed"))
                .block();
    }

    private boolean isSafe(String name) {
        return name != null && name.length() <= 200 && !name.contains("..") && SAFE_NAME.matcher(name).matches();
    }
}