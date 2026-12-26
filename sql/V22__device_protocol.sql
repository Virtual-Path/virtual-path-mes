USE mes_db;

-- =====================================================
-- V22__device_protocol.sql
-- Add dash_device_status.protocol for the device connectivity source
-- (MQTT, MODBUS_TCP, OPC_UA, SECS_GEM, HTTP, custom).
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'dash_device_status'
      AND COLUMN_NAME = 'protocol'
);
SET @sql = IF(@col_exists = 0,
    'ALTER TABLE `dash_device_status` ADD COLUMN `protocol` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT ''Access protocol: MQTT/MODBUS_TCP/OPC_UA/SECS_GEM/HTTP'' AFTER `device_type`',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V22');
