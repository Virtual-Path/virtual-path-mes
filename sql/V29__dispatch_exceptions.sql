USE mes_db;

-- =====================================================
-- V29__dispatch_exceptions.sql
-- M6: scenario parameter dispatch (batch -> commands -> whitelist -> gateway ack)
--     and exception grading rules (rule -> case -> action -> AI suggestion).
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------
-- 1. Dispatch batches
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS `dispatch_batch` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `scenario_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Source scenario id',
    `scenario_json` longtext COLLATE utf8mb4_unicode_ci COMMENT 'Scenario v1 document snapshot used for command generation',
    `snapshot_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Optional simulation snapshot id',
    `version` int NOT NULL DEFAULT '1' COMMENT 'Batch version (increments per scenario)',
    `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / DRY_RUN / APPROVED / DISPATCHING / COMPLETED / FAILED / ROLLED_BACK',
    `created_by` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Creator',
    `approved_by` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Approver',
    `note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Free-form note',
    `events_json` longtext COLLATE utf8mb4_unicode_ci COMMENT 'Append-only JSON array of transition/audit events',
    `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    KEY `idx_dispatch_batch_status` (`status`, `created_at`),
    KEY `idx_dispatch_batch_scenario` (`scenario_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Parameter dispatch batches';

-- -----------------------------------------------------
-- 2. Dispatch commands (one writable device point per row)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS `dispatch_command` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `batch_id` bigint NOT NULL COMMENT 'Owning dispatch_batch.id',
    `device_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target device id',
    `address` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device point address (e.g. holding:40001)',
    `data_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UInt16' COMMENT 'UInt16 / Int16 / UInt32 / Int32 / Float32 / Boolean',
    `value_text` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Resolved target value (text)',
    `previous_value_text` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Value before dispatch (used for rollback; NULL = type default)',
    `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SENT / ACKED / FAILED / ROLLED_BACK',
    `idempotency_key` varchar(160) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Unique idempotency key sent to the device gateway',
    `sent_at` datetime DEFAULT NULL COMMENT 'Time sent to the device gateway',
    `acked_at` datetime DEFAULT NULL COMMENT 'Time acknowledged by the device gateway',
    `readback_value` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Value read back from the device after write',
    `error_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Gateway/device error message',
    `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_dispatch_command_idem` (`idempotency_key`),
    KEY `idx_dispatch_command_batch` (`batch_id`, `id`),
    KEY `idx_dispatch_command_device` (`device_id`, `address`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Parameter dispatch commands';

-- -----------------------------------------------------
-- 3. Dispatch whitelist (writable point allow-list)
--    address_pattern: exact match ("holding:40001") or trailing wildcard
--    prefix ("holding:*", "holding:400*"). data_type "*" matches any type.
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS `dispatch_whitelist` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `device_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device id the rule applies to',
    `address_pattern` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Exact address or prefix pattern ending with *',
    `data_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '*' COMMENT 'Allowed data type, * = any',
    `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1 = enabled, 0 = disabled',
    `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Remark',
    `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_dispatch_whitelist_device_pattern` (`device_id`, `address_pattern`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Writable point whitelist for parameter dispatch';

-- Demo whitelist rows so the scenario demo devices (line-mes-01, PLC-01) and the shipped
-- reference scenarios (whose scenarioId is the default device fallback when a station has no
-- `device:<id>` tag and metadata.deviceId is absent) work out of the box.
INSERT IGNORE INTO `dispatch_whitelist` (`device_id`, `address_pattern`, `data_type`, `enabled`, `remark`) VALUES
    ('line-mes-01', 'holding:*', '*', 1, 'Demo: allow all holding registers on the MES demo line device'),
    ('line-mes-01', 'coil:*', '*', 1, 'Demo: allow all coils on the MES demo line device'),
    ('PLC-01', 'holding:*', '*', 1, 'Demo: allow all holding registers on PLC-01'),
    ('PLC-01', 'coil:*', '*', 1, 'Demo: allow all coils on PLC-01'),
    ('PLC-01', 'holding:400*', 'UInt16', 1, 'Demo: prefix whitelist for 400xx holding registers'),
    ('scn_inspection_line', 'holding:*', '*', 1, 'Demo: allow holding registers for the inspection line reference scenario'),
    ('scn_machining_cell', 'holding:*', '*', 1, 'Demo: allow holding registers for the machining cell reference scenario');

-- -----------------------------------------------------
-- 4. Exception grading rules
--    condition_json: flat predicate object (ANDed), e.g.
--      {"alarmLevel":"CRITICAL","source":"device"} or {"qualityDefectRateGt":0.05}
--    level: AUTO_RESOLVE / DEGRADE / MANUAL (higher priority value wins)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS `exception_rule` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Rule name',
    `priority` int NOT NULL DEFAULT '100' COMMENT 'Higher value = higher priority (ties broken by lower id)',
    `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1 = enabled, 0 = disabled',
    `condition_json` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Predicate DSL condition (JSON object)',
    `level` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'MANUAL' COMMENT 'AUTO_RESOLVE / DEGRADE / MANUAL',
    `action_config` text COLLATE utf8mb4_unicode_ci COMMENT 'Action flags JSON, e.g. {"notify":true,"markDegraded":true,"createMaintenanceProposal":false}',
    `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    KEY `idx_exception_rule_enabled_priority` (`enabled`, `priority`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Exception grading rules';

-- Demo rules (explicit ids make INSERT IGNORE idempotent).
INSERT IGNORE INTO `exception_rule` (`id`, `name`, `priority`, `enabled`, `condition_json`, `level`, `action_config`) VALUES
    (1, 'Critical device alarm auto-resolve', 100, 1, '{"alarmLevel":"CRITICAL","source":"device"}', 'AUTO_RESOLVE', '{"notify":true,"markDegraded":false,"createMaintenanceProposal":false}'),
    (2, 'Device fault -> degrade operation', 80, 1, '{"deviceStatus":"FAULT"}', 'DEGRADE', '{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}'),
    (3, 'Quality defect rate above 5% -> degrade', 60, 1, '{"qualityDefectRateGt":0.05}', 'DEGRADE', '{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}'),
    (4, 'Order delay above 30 min -> manual handling', 40, 1, '{"delayMinutesGt":30}', 'MANUAL', '{"notify":true,"markDegraded":false,"createMaintenanceProposal":true}');

-- -----------------------------------------------------
-- 5. Exception cases
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS `exception_case` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
    `source_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'ALARM / QUALITY / DEVICE / MANUAL',
    `source_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Source entity id (alarm id, work order id, ...)',
    `device_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Related device id',
    `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Case title',
    `detail` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Case detail',
    `facts_json` text COLLATE utf8mb4_unicode_ci COMMENT 'Facts used for rule evaluation (JSON object)',
    `rule_id` bigint DEFAULT NULL COMMENT 'Matched exception_rule.id (NULL = default fallback MANUAL)',
    `level` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AUTO_RESOLVE / DEGRADE / MANUAL',
    `action` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Executed action (AUTO_RESOLVE / DEGRADE / MANUAL)',
    `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN / AUTO_RESOLVED / DEGRADED / ESCALATED / RESOLVED',
    `ai_suggestion` text COLLATE utf8mb4_unicode_ci COMMENT 'AI / rule-based handling suggestion',
    `handled_by` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Handler (system or user)',
    `handled_at` datetime DEFAULT NULL COMMENT 'Handled time',
    `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
    `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
    PRIMARY KEY (`id`),
    KEY `idx_exception_case_status` (`status`, `created_at`),
    KEY `idx_exception_case_level` (`level`),
    KEY `idx_exception_case_device` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Exception grading cases';

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database migration marker';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V29');
