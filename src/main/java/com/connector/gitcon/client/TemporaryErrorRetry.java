package com.connector.gitcon.client;

import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

final class TemporaryErrorRetry {

    private static final int MAX_RETRIES = 2;

    private TemporaryErrorRetry() {
    }

    static Retry withDelay(Duration delay) {
        return Retry.backoff(MAX_RETRIES, delay)
                .filter(TemporaryErrorRetry::isTemporary)
                .onRetryExhaustedThrow((spec, signal) -> signal.failure());
    }

    private static boolean isTemporary(Throwable error) {
        return error instanceof TimeoutException
                || error instanceof WebClientRequestException
                || error instanceof WebClientResponseException response
                        && (response.getStatusCode().value() == 429 || response.getStatusCode().is5xxServerError());
    }
}