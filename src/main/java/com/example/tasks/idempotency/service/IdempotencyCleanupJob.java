package com.example.tasks.idempotency.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduling is enabled only together with this job, so switching it off leaves no scheduler
 * running.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.idempotency.cleanup-enabled", havingValue = "true")
class IdempotencyCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJob.class);

    private final IdempotencyService service;

    IdempotencyCleanupJob(IdempotencyService service) {
        this.service = service;
    }

    // Same key as AppProperties.Idempotency#cleanupCron
    @Scheduled(cron = "${app.idempotency.cleanup-cron}")
    void run() {
        log.info("Removed {} expired idempotency keys", service.deleteExpired());
    }
}
