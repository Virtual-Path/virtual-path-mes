USE mes_db;

-- =====================================================
-- V28__twin_point_binding.sql
-- M5: PLC / telemetry point -> 3D twin model property bindings used by the
-- runtime dispatcher (Kafka mes-device-data -> WebSocket twin.point.update).
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `twin_point_binding` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `device_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device code (dash_device_status.device_code) or * for any device',
    `point_key` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Telemetry point key, e.g. holding:40001 / db:1:0 / mqtt:speed / temperature',
    `model_instance_id` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '3D twin model instance id (scenario station id)',
    `property` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target model property: state / runState / speed / temperature / utilization ...',
    `value_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'number' COMMENT 'Value type: number / boolean / string / enum',
    `mapping` json DEFAULT NULL COMMENT 'Mapping spec: {scale, offset, enumMap, bitIndex, min, max, enumDefault, ...}',
    `enabled` tinyint(1) NOT NULL DEFAULT 1 COMMENT '1 enabled / 0 disabled',
    `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Remark',
    `deleted` int DEFAULT '0' COMMENT 'Logical delete flag (kept 0; CRUD uses physical delete)',
    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_twin_binding_point` (`device_id`, `point_key`, `model_instance_id`, `property`),
    KEY `idx_twin_binding_device` (`device_id`, `enabled`),
    KEY `idx_twin_binding_model` (`model_instance_id`),
    KEY `idx_twin_binding_property` (`property`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PLC / telemetry point to 3D twin model property bindings';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V28');
