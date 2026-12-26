USE mes_db;

-- =====================================================
-- V24__audit_log.sql
-- Append-only structured audit log for security-sensitive actions,
-- token lifecycle, connector configuration and AI write confirmations.
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `sys_audit_log` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `actor_user_id` bigint DEFAULT NULL COMMENT 'Actor user ID (owner for API tokens)',
    `actor_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Actor display name / token name',
    `actor_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'USER' COMMENT 'Actor type: USER / API_TOKEN / SYSTEM / ANONYMOUS',
    `action` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Action code, e.g. auth.login / api_token.create',
    `resource_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Resource type',
    `resource_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Resource identifier',
    `result` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'SUCCESS' COMMENT 'Result: SUCCESS / FAILURE / DENIED',
    `correlation_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Correlation / trace ID',
    `ip_address` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Client IP address',
    `detail` text COLLATE utf8mb4_unicode_ci COMMENT 'Sanitized JSON metadata (never secrets or passwords)',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Event time',
    PRIMARY KEY (`id`),
    KEY `idx_audit_action_time` (`action`, `create_time`),
    KEY `idx_audit_actor` (`actor_user_id`, `create_time`),
    KEY `idx_audit_resource` (`resource_type`, `resource_id`),
    KEY `idx_audit_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Append-only audit log';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V24');
