USE mes_db;

-- =====================================================
-- V27__maintenance_proposals.sql
-- AI / condition-monitoring predictive maintenance proposals with an
-- approval workflow that creates a maintenance work order.
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `ai_maintenance_proposal` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `device_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device code',
    `device_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Device name',
    `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Proposal title',
    `description` text COLLATE utf8mb4_unicode_ci COMMENT 'Finding / reason',
    `severity` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'MEDIUM' COMMENT 'LOW / MEDIUM / HIGH',
    `suggested_action` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Suggested maintenance action',
    `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED',
    `work_order_id` bigint DEFAULT NULL COMMENT 'Created maintenance work order ID',
    `create_by` bigint DEFAULT NULL COMMENT 'Creator user ID',
    `decided_by` bigint DEFAULT NULL COMMENT 'Approver / rejector user ID',
    `decided_at` datetime DEFAULT NULL COMMENT 'Decision time',
    `decision_remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Decision remark',
    `deleted` int DEFAULT '0' COMMENT 'Logical delete flag',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    KEY `idx_maint_proposal_status` (`status`, `create_time`),
    KEY `idx_maint_proposal_device` (`device_code`),
    KEY `idx_maint_proposal_wo` (`work_order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Predictive maintenance proposals';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V27');
