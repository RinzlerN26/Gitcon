package com.connector.gitcon.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class WebClientConfig {

    @Bean
    public WebClient webClient(GithubConfig githubConfig) {
        return WebClient.builder()
                .baseUrl(githubConfig.getBaseUrl())
                .defaultHeader("Accept", "application/vnd.github+json")
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(16 * 1024 * 1024))
                .build();
    }
}