package com.mes.auth.service;

import com.mes.common.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Bounds audit storage by retention window ({@code mes.audit.retention-days}).
 * Runs daily at 03:15 by default.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditRetentionJob {

    private final AuditService auditService;

    @Value("${mes.audit.retention-days:180}")
    private int retentionDays;

    @Scheduled(cron = "${mes.audit.retention-cron:0 15 3 * * *}")
    public void purgeExpired() {
        if (retentionDays <= 0) {
            return;
        }
        try {
            int removed = auditService.purgeBefore(LocalDateTime.now().minusDays(retentionDays));
            if (removed > 0) {
                log.info("Purged {} audit log rows older than {} days", removed, retentionDays);
            }
        } catch (Exception e) {
            log.warn("Audit retention purge failed: {}", e.getMessage());
        }
    }
}
