package com.securecommerce.platform.fraud.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Dedicated, bounded executor configuration for fraud risk evaluation.
 * Decouples background fraud analysis from checkout threads and prevents
 * unbounded thread creation under traffic spikes.
 */
@Slf4j
@Configuration
public class FraudExecutorConfig {

    @Bean(name = "fraudEvaluationExecutor")
    public ThreadPoolTaskExecutor fraudEvaluationExecutor(
            @Value("${shopivo.fraud.executor.core-pool-size:4}") int corePoolSize,
            @Value("${shopivo.fraud.executor.max-pool-size:8}") int maxPoolSize,
            @Value("${shopivo.fraud.executor.queue-capacity:500}") int queueCapacity,
            @Value("${shopivo.fraud.executor.keep-alive-seconds:60}") int keepAliveSeconds
    ) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(keepAliveSeconds);
        executor.setThreadNamePrefix("fraud-eval-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);

        // Custom RejectedExecutionHandler to log queue saturation metrics clearly
        executor.setRejectedExecutionHandler((runnable, exec) -> {
            log.error("CRITICAL: Fraud evaluation executor rejected task! Pool size: {}, Active threads: {}, Queue capacity: {}, Current queue size: {}",
                    exec.getPoolSize(), exec.getActiveCount(), queueCapacity, exec.getQueue().size());
            throw new RejectedExecutionException("Fraud evaluation executor queue is saturated (capacity: " + queueCapacity + ")");
        });

        executor.initialize();
        log.info("Initialized dedicated fraud evaluation executor: corePoolSize={}, maxPoolSize={}, queueCapacity={}",
                corePoolSize, maxPoolSize, queueCapacity);
        return executor;
    }

    @Bean(name = "fraudShadowExecutor")
    public ThreadPoolTaskExecutor fraudShadowExecutor(
            @Value("${shopivo.fraud.shadow.executor.core-pool-size:2}") int corePoolSize,
            @Value("${shopivo.fraud.shadow.executor.max-pool-size:4}") int maxPoolSize,
            @Value("${shopivo.fraud.shadow.executor.queue-capacity:200}") int queueCapacity,
            @Value("${shopivo.fraud.shadow.executor.keep-alive-seconds:60}") int keepAliveSeconds
    ) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(keepAliveSeconds);
        executor.setThreadNamePrefix("fraud-shadow-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.setRejectedExecutionHandler((runnable, exec) -> {
            log.warn("Shadow ML executor queue saturated (capacity: {}); dropping shadow task safely.", queueCapacity);
            throw new RejectedExecutionException("Fraud shadow executor saturated");
        });
        executor.initialize();
        log.info("Initialized dedicated fraud shadow executor: corePoolSize={}, maxPoolSize={}, queueCapacity={}",
                corePoolSize, maxPoolSize, queueCapacity);
        return executor;
    }
}
