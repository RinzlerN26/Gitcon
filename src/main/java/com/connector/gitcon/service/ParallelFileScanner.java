package com.connector.gitcon.service;

import com.connector.gitcon.exception.UpstreamTimeoutException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.IntConsumer;

@Component
public class ParallelFileScanner {

    private final Executor fileScanExecutor;
    private final Duration timeout;

    public ParallelFileScanner(
            @Qualifier("fileScanExecutor") Executor fileScanExecutor,
            @Value("${scan.timeout}") Duration timeout) {
        this.fileScanExecutor = fileScanExecutor;
        this.timeout = timeout;
    }

    public <T, R> List<R> scanAll(
            List<T> files,
            Function<T, R> scanFile,
            IntConsumer onProgress) throws InterruptedException {

        CompletionService<R> finished = new ExecutorCompletionService<>(fileScanExecutor);
        List<Future<R>> results = new ArrayList<>();
        long deadline = System.nanoTime() + timeout.toNanos();

        try {
            for (T file : files) {
                results.add(finished.submit(() -> scanFile.apply(file)));
            }

            for (int scanned = 1; scanned <= files.size(); scanned++) {
                waitForNext(finished, deadline);
                onProgress.accept(scanned);
            }

            return results.stream().map(Future::resultNow).toList();
        } finally {
            results.reversed().forEach(result -> result.cancel(true));
        }
    }

    private void waitForNext(CompletionService<?> finished, long deadline) throws InterruptedException {

        Future<?> next = finished.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);

        if (next == null) {
            throw new UpstreamTimeoutException("Scan took too long and was stopped");
        }

        try {
            next.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw new IllegalStateException(e.getCause());
        }
    }
}