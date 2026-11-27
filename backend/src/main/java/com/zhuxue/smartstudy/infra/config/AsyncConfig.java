package com.zhuxue.smartstudy.infra.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 异步执行配置：AI 批改采用异步任务（接口清单 2.6 Q23，submit/regrade 返回 202）。
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "gradingExecutor")
    public Executor gradingExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("grading-");
        executor.setTaskDecorator(new RequestContextTaskDecorator());
        executor.initialize();
        return executor;
    }

    /** 知识图解图片生成执行器（V2.11 M5 第二步）：单并发串行逐张生成，避免图像接口限流 */
    @Bean(name = "knowledgeGraphExecutor")
    public Executor knowledgeGraphExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("kg-image-");
        executor.setTaskDecorator(new RequestContextTaskDecorator());
        executor.initialize();
        return executor;
    }

    /** AI 出题任务执行器（V2.11）：逐题串行真实调用模型，进度逐题落库，前端轮询展示 */
    @Bean(name = "aiGenerateExecutor")
    public Executor aiGenerateExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("ai-gen-");
        executor.setTaskDecorator(new RequestContextTaskDecorator());
        executor.initialize();
        return executor;
    }
}
