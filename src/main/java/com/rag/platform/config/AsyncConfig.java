package com.rag.platform.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * Application-wide async executor used both by Spring's {@code @Async} and by the
 * {@link com.rag.platform.pipeline.async.ExecutorPipelineRunner} fallback runner.
 */
@Configuration
@RequiredArgsConstructor
public class AsyncConfig {

    private final AppProperties props;

    @Bean(name = "ragTaskExecutor")
    public Executor ragTaskExecutor() {
        AppProperties.Async.Executor e = props.getAsync().getExecutor();
        ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(e.getCorePoolSize());
        pool.setMaxPoolSize(e.getMaxPoolSize());
        pool.setQueueCapacity(e.getQueueCapacity());
        pool.setThreadNamePrefix("rag-pipeline-");
        pool.setWaitForTasksToCompleteOnShutdown(true);
        pool.setAwaitTerminationSeconds(60);
        pool.initialize();
        return pool;
    }
}
