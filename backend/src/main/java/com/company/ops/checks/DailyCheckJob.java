package com.company.ops.checks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@ConditionalOnProperty(name = "ops.checks.enabled", havingValue = "true")
public class DailyCheckJob {

    private static final Logger log = LoggerFactory.getLogger(DailyCheckJob.class);

    private final DailyCheckService service;

    public DailyCheckJob(DailyCheckService service) {
        this.service = service;
    }

    @Scheduled(cron = "${ops.checks.cron:0 0 2 * * *}")
    public void run() {
        Map<String, Long> result = service.run();
        long total = result.values().stream().mapToLong(Long::longValue).sum();
        if (total == 0) {
            log.info("daily data-quality checks passed: {}", result);
        } else {
            log.warn("daily data-quality checks found {} issue(s): {}", total, result);
        }
    }
}
