USE mes_db;

-- =====================================================
-- Virtual Path MES - V19 basic data and schema hardening
-- 1) Add bom_item.update_time so BaseEntity insert/update maps cleanly
-- 2) Normalize legacy Chinese material_type values to standard codes
-- 3) Align status / reference column comments with application behavior
-- 4) Ensure schema_migration_marker exists in upgrade path (V10_1 marker)
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库迁移标记表';

ALTER TABLE `schema_migration_marker`
    CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE `schema_migration_marker` COMMENT = '数据库迁移标记表';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V10_1');

DROP PROCEDURE IF EXISTS mes_v19_add_column_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v19_add_column_if_missing(
    IN tbl_name  VARCHAR(64),
    IN col_name  VARCHAR(64),
    IN col_def   VARCHAR(512)
)
BEGIN
    IF EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.TABLES
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl_name
    ) AND NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = tbl_name
          AND COLUMN_NAME = col_name
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl_name, '` ADD COLUMN `', col_name, '` ', col_def);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
        SELECT CONCAT('[OK] Added column ', tbl_name, '.', col_name) AS result;
    ELSE
        SELECT CONCAT('[SKIP] ', tbl_name, '.', col_name, ' already present or table absent') AS result;
    END IF;
END //
DELIMITER ;

CALL mes_v19_add_column_if_missing(
    'bom_item',
    'update_time',
    'datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT ''更新时间'' AFTER create_time'
);

DROP PROCEDURE IF EXISTS mes_v19_add_column_if_missing;

UPDATE `material`
SET `material_type` = CASE `material_type`
    WHEN '原材料' THEN 'RAW'
    WHEN '半成品' THEN 'SEMI'
    WHEN '成品' THEN 'FINISHED'
    WHEN '辅助' THEN 'SUPPLY'
    WHEN '辅助材料' THEN 'SUPPLY'
    ELSE `material_type`
END
WHERE `material_type` IN ('原材料', '半成品', '成品', '辅助', '辅助材料');

ALTER TABLE `material`
    MODIFY COLUMN `material_type` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL
    COMMENT '物料类型: RAW/SEMI/FINISHED/SUPPLY';

ALTER TABLE `bom`
    MODIFY COLUMN `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT'
    COMMENT '状态: DRAFT/VALIDATED/PUBLISHED/RELEASED';

ALTER TABLE `mes_production_line`
    MODIFY COLUMN `status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'NORMAL'
    COMMENT '状态: NORMAL/STOPPED';

ALTER TABLE `mes_workstation`
    MODIFY COLUMN `status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'IDLE'
    COMMENT '状态: IDLE/RUNNING/STOPPED';

ALTER TABLE `inventory_transaction`
    MODIFY COLUMN `reference_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL
    COMMENT '关联类型: WORK_ORDER/BOM/QC/ADJUST';
