USE mes_db;

-- =====================================================
-- V23__api_tokens.sql
-- Scoped API tokens for external integrations and service accounts.
-- Only SHA-256 token hashes are stored; plaintext is shown once on creation.
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `sys_api_token` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Token display name',
    `token_prefix` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Token prefix for identification',
    `token_hash` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SHA-256 hex digest of the raw token',
    `scopes` varchar(1000) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Comma-separated permission codes',
    `owner_user_id` bigint NOT NULL COMMENT 'Owner / creator user ID',
    `expires_at` datetime NOT NULL COMMENT 'Expiration time',
    `revoked_at` datetime DEFAULT NULL COMMENT 'Revocation time (NULL means active)',
    `last_used_at` datetime DEFAULT NULL COMMENT 'Last usage time',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    `deleted` int DEFAULT '0' COMMENT 'Logical delete flag',
    `version` int DEFAULT '0' COMMENT 'Optimistic lock version',
    `deleted_time` datetime DEFAULT NULL COMMENT 'Deletion time',
    `deleted_by` bigint DEFAULT NULL COMMENT 'Deleted by user ID',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_api_token_hash` (`token_hash`),
    KEY `idx_api_token_owner` (`owner_user_id`),
    KEY `idx_api_token_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Scoped API tokens';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V23');
