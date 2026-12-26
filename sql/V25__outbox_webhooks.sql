USE mes_db;

-- =====================================================
-- V25__outbox_webhooks.sql
-- Transactional outbox, webhook subscriptions and delivery history
-- for signed external event delivery.
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `sys_outbox_event` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `event_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Unique event UUID',
    `event_type` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Dot-separated event type, e.g. workorder.created',
    `aggregate_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Aggregate type',
    `aggregate_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Aggregate identifier',
    `correlation_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Correlation ID',
    `envelope` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Canonical event envelope JSON',
    `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / PUBLISHED / FAILED',
    `retry_count` int NOT NULL DEFAULT 0 COMMENT 'Dispatch retry count',
    `next_retry_at` datetime DEFAULT NULL COMMENT 'Next dispatch attempt time',
    `published_at` datetime DEFAULT NULL COMMENT 'Fan-out completed time',
    `last_error` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Last dispatch error',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_outbox_event_id` (`event_id`),
    KEY `idx_outbox_status_next` (`status`, `next_retry_at`),
    KEY `idx_outbox_type` (`event_type`),
    KEY `idx_outbox_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Transactional outbox events';

CREATE TABLE IF NOT EXISTS `sys_webhook_subscription` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Subscription name',
    `url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target HTTPS/HTTP endpoint',
    `event_types` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '*' COMMENT 'Comma-separated event types or *',
    `secret` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'HMAC signing secret',
    `active` tinyint NOT NULL DEFAULT 1 COMMENT '1 active, 0 disabled',
    `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Description',
    `create_by` bigint DEFAULT NULL COMMENT 'Creator user ID',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    `deleted` int NOT NULL DEFAULT 0 COMMENT 'Logical delete flag',
    PRIMARY KEY (`id`),
    KEY `idx_webhook_sub_active` (`active`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Webhook subscriptions';

CREATE TABLE IF NOT EXISTS `sys_webhook_delivery` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `subscription_id` bigint NOT NULL COMMENT 'Subscription ID',
    `outbox_event_id` bigint DEFAULT NULL COMMENT 'Outbox event ID',
    `event_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Event UUID',
    `event_type` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Event type',
    `url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target URL snapshot',
    `request_body` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Canonical envelope JSON sent',
    `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS / FAILED / DEAD',
    `attempt` int NOT NULL DEFAULT 0 COMMENT 'Attempts made',
    `max_attempts` int NOT NULL DEFAULT 5 COMMENT 'Maximum attempts before DEAD',
    `http_status` int DEFAULT NULL COMMENT 'Last HTTP status code',
    `error_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Last error message',
    `next_retry_at` datetime DEFAULT NULL COMMENT 'Next retry time',
    `last_attempt_at` datetime DEFAULT NULL COMMENT 'Last attempt time',
    `delivered_at` datetime DEFAULT NULL COMMENT 'Successful delivery time',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    KEY `idx_webhook_delivery_due` (`status`, `next_retry_at`),
    KEY `idx_webhook_delivery_sub` (`subscription_id`, `create_time`),
    KEY `idx_webhook_delivery_event` (`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Webhook delivery history';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V25');
