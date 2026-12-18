USE mes_db;

-- =====================================================
-- Virtual Path MES - V17 fix alarm_event.level schema drift
-- 旧版 V5 创建了 level 列，但 init.sql 重新导出时漏掉，
-- 导致 AlarmEvent 实体查询 Unknown column 'level'。幂等补齐。
-- =====================================================

DROP PROCEDURE IF EXISTS mes_v17_add_column_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v17_add_column_if_missing(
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

CALL mes_v17_add_column_if_missing('dash_alarm_event', 'level', "varchar(32) DEFAULT 'WARNING' COMMENT '告警级别: CRITICAL/WARNING/INFO' AFTER message");

DROP PROCEDURE IF EXISTS mes_v17_add_column_if_missing;
