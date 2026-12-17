package com.finguard.monitoring;

import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
@EnableScheduling
class PipelineConfig {
    @Bean
    ThreadPoolTaskScheduler scoringScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("scoring-");
        return scheduler;
    }

    @Bean
    ThreadPoolTaskScheduler investigationScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("investigation-");
        return scheduler;
    }
}
