USE mes_db;

-- =====================================================
-- Virtual Path MES - V18 work_report 报工审核字段
-- 支持「报工审核」系统设置：报工记录可进入待审核状态，审核通过后才计入工单完成数量。
-- 幂等：仅当列不存在时添加，可安全重复执行。
-- =====================================================

DROP PROCEDURE IF EXISTS mes_v18_add_column_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v18_add_column_if_missing(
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

CALL mes_v18_add_column_if_missing('wo_work_report', 'audit_status', "varchar(20) NOT NULL DEFAULT 'APPROVED' COMMENT '审核状态: PENDING/APPROVED/REJECTED' AFTER remark");
CALL mes_v18_add_column_if_missing('wo_work_report', 'audit_remark', "varchar(500) DEFAULT NULL COMMENT '审核意见' AFTER audit_status");
CALL mes_v18_add_column_if_missing('wo_work_report', 'audit_by', "bigint DEFAULT NULL COMMENT '审核人ID' AFTER audit_remark");
CALL mes_v18_add_column_if_missing('wo_work_report', 'audit_time', "datetime DEFAULT NULL COMMENT '审核时间' AFTER audit_by");

-- 迁移前已存在的历史报工记录均视为已通过
UPDATE `wo_work_report` SET `audit_status` = 'APPROVED' WHERE `audit_status` IS NULL OR `audit_status` = '';

DROP PROCEDURE IF EXISTS mes_v18_add_column_if_missing;
