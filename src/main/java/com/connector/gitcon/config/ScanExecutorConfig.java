package com.connector.gitcon.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class ScanExecutorConfig {

    @Bean
    public ThreadPoolTaskExecutor scanExecutor(
            @Value("${scan.max-running}") int maxRunning,
            @Value("${scan.max-waiting}") int maxWaiting) {

        ThreadPoolTaskExecutor executor = createExecutor("scan-", maxRunning);
        executor.setQueueCapacity(maxWaiting);
        return executor;
    }

    @Bean
    public ThreadPoolTaskExecutor fileScanExecutor(
            @Value("${scan.max-parallel-files}") int maxParallelFiles) {

        return createExecutor("file-scan-", maxParallelFiles);
    }

    private ThreadPoolTaskExecutor createExecutor(String threadNamePrefix, int threads) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(threadNamePrefix);
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        return executor;
    }
}