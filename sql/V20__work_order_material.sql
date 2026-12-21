USE mes_db;

-- =====================================================
-- Virtual Path MES - V20 work order material / BOM linkage
-- 1) Link work orders to product material and BOM
-- 2) Track finished-goods receipt idempotency
-- 3) Create wo_material_issue for issue / return totals
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库迁移标记表';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V10_1');

DROP PROCEDURE IF EXISTS mes_v20_add_column_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v20_add_column_if_missing(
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

CALL mes_v20_add_column_if_missing(
    'wo_work_order',
    'product_id',
    'bigint DEFAULT NULL COMMENT ''产品物料ID'' AFTER `process_template_id`'
);
CALL mes_v20_add_column_if_missing(
    'wo_work_order',
    'bom_id',
    'bigint DEFAULT NULL COMMENT ''BOM ID'' AFTER `product_id`'
);
CALL mes_v20_add_column_if_missing(
    'wo_work_order',
    'finished_stock_posted',
    'tinyint NOT NULL DEFAULT ''0'' COMMENT ''完工成品是否已入库: 1是 0否'' AFTER `bom_id`'
);

DROP PROCEDURE IF EXISTS mes_v20_add_column_if_missing;

DROP PROCEDURE IF EXISTS mes_v20_add_index_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v20_add_index_if_missing(
    IN tbl_name  VARCHAR(64),
    IN idx_name  VARCHAR(64),
    IN idx_cols  VARCHAR(255)
)
BEGIN
    IF EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.TABLES
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl_name
    ) AND NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = tbl_name
          AND INDEX_NAME = idx_name
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl_name, '` ADD INDEX `', idx_name, '` (', idx_cols, ')');
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
        SELECT CONCAT('[OK] Added index ', tbl_name, '.', idx_name) AS result;
    ELSE
        SELECT CONCAT('[SKIP] ', tbl_name, '.', idx_name, ' already present or table absent') AS result;
    END IF;
END //
DELIMITER ;

CALL mes_v20_add_index_if_missing('wo_work_order', 'idx_wo_product_id', '`product_id`');
CALL mes_v20_add_index_if_missing('wo_work_order', 'idx_wo_bom_id', '`bom_id`');

DROP PROCEDURE IF EXISTS mes_v20_add_index_if_missing;

CREATE TABLE IF NOT EXISTS `wo_material_issue` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `work_order_id` bigint NOT NULL COMMENT '工单ID',
  `material_id` bigint NOT NULL COMMENT '物料ID',
  `required_quantity` decimal(14,4) NOT NULL DEFAULT '0.0000' COMMENT 'BOM需求数量(含损耗)',
  `issued_quantity` decimal(14,4) NOT NULL DEFAULT '0.0000' COMMENT '累计领料数量',
  `returned_quantity` decimal(14,4) NOT NULL DEFAULT '0.0000' COMMENT '累计退料数量',
  `unit` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '单位',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wo_material` (`work_order_id`,`material_id`),
  KEY `idx_wo_material_material` (`material_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工单物料领用汇总表';

ALTER TABLE `wo_material_issue` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE `wo_material_issue` COMMENT = '工单物料领用汇总表';

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V20');
