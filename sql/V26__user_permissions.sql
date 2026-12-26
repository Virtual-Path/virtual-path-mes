USE mes_db;

-- =====================================================
-- V26__user_permissions.sql
-- Fine-grained per-user permission overrides (ALLOW / DENY) layered on top
-- of role permissions for exceptions such as temporary access grants or
-- targeted restrictions. Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `sys_user_permission` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `user_id` bigint NOT NULL COMMENT 'User ID',
    `permission_code` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Permission code from sys_permission',
    `effect` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ALLOW' COMMENT 'ALLOW / DENY',
    `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Reason or note',
    `create_by` bigint DEFAULT NULL COMMENT 'Granted by user ID',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_permission` (`user_id`, `permission_code`),
    KEY `idx_user_permission_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Per-user permission overrides';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V26');
