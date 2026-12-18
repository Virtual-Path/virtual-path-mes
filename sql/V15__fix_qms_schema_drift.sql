-- =====================================================
-- Virtual Path MES - Fix QMS schema drift
-- Version: 15
-- Description: 修复旧版 V3 迁移造成的质量模块表结构漂移
--
-- 背景
-- ----
-- 历史版本 sql/V3__init_quality.sql 含有
--     DROP TABLE IF EXISTS qms_quality_record;
--     DROP TABLE IF EXISTS qms_traceability;
--     CREATE TABLE ...（另一套列定义）
-- 因此任何执行过旧版 V3 的数据库，其质量表结构都不是 init.sql 所定义的
-- 权威结构，而是 V3 自带的一套不兼容定义：
--
--   qms_traceability 旧列：work_order_no, product_name, process_name,
--                        process_no, result, start_time, end_time
--   Traceability 实体所需：process_step, material_batch_no, equipment_id,
--                        operator_id, param_snapshot, quality_result
--
-- 结果是质量追溯接口在升级路径上直接报 Unknown column，而全新安装
-- （只导 init.sql）却正常——两条路径行为不一致。
--
-- 本脚本
-- ----
-- 1) 以「缺列才补」的方式对齐到权威 schema，不删除任何数据；
-- 2) 旧的多余列保留（避免破坏依赖它们的历史报表），仅标注废弃；
-- 3) 可安全重复执行。
-- =====================================================

USE mes_db;

DROP PROCEDURE IF EXISTS mes_v15_add_column_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v15_add_column_if_missing(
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

-- ---------- qms_traceability：对齐 Traceability 实体 ----------
CALL mes_v15_add_column_if_missing('qms_traceability', 'process_step',      "varchar(50) DEFAULT NULL COMMENT '工序步骤'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'material_batch_no', "varchar(50) DEFAULT NULL COMMENT '物料批次号'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'equipment_id',      "bigint DEFAULT NULL COMMENT '设备ID'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'operator_id',       "bigint DEFAULT NULL COMMENT '操作员ID'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'param_snapshot',    "text COMMENT '参数快照(JSON)'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'quality_result',    "varchar(20) DEFAULT NULL COMMENT '质量结果'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'update_time',       "datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'deleted',           "int DEFAULT '0' COMMENT '逻辑删除'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'version',           "int DEFAULT '0' COMMENT '乐观锁版本号'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'deleted_time',      "datetime DEFAULT NULL COMMENT '删除时间'");
CALL mes_v15_add_column_if_missing('qms_traceability', 'deleted_by',        "bigint DEFAULT NULL COMMENT '删除人ID'");

-- ---------- qms_quality_record：对齐 QualityRecord 实体 ----------
CALL mes_v15_add_column_if_missing('qms_quality_record', 'work_order_no',  "varchar(50) DEFAULT NULL COMMENT '工单编号'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'device_id',      "bigint DEFAULT NULL COMMENT '设备ID'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'workstation_id', "bigint DEFAULT NULL COMMENT '工位ID'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'operator_id',    "bigint DEFAULT NULL COMMENT '操作员ID'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'defect_desc',    "varchar(500) DEFAULT NULL COMMENT '缺陷描述'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'remark',         "varchar(500) DEFAULT NULL COMMENT '备注'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'create_time',    "datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'update_time',    "datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'deleted',        "int DEFAULT '0' COMMENT '逻辑删除'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'version',        "int DEFAULT '0' COMMENT '乐观锁版本号'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'deleted_time',   "datetime DEFAULT NULL COMMENT '删除时间'");
CALL mes_v15_add_column_if_missing('qms_quality_record', 'deleted_by',     "bigint DEFAULT NULL COMMENT '删除人ID'");

DROP PROCEDURE IF EXISTS mes_v15_add_column_if_missing;

-- ---------- 补齐 V5_5 应有但缺失的唯一索引（全新安装与升级安装保持一致）----------
DROP PROCEDURE IF EXISTS mes_v15_ensure_unique;

DELIMITER //
CREATE PROCEDURE mes_v15_ensure_unique(
    IN tbl_name VARCHAR(64),
    IN idx_name VARCHAR(64),
    IN idx_cols VARCHAR(255)
)
BEGIN
    DECLARE cur_cols VARCHAR(255);

    SELECT GROUP_CONCAT(s.COLUMN_NAME ORDER BY s.SEQ_IN_INDEX) INTO cur_cols
    FROM INFORMATION_SCHEMA.STATISTICS s
    WHERE s.TABLE_SCHEMA = DATABASE()
      AND s.TABLE_NAME = tbl_name
      AND s.INDEX_NAME = idx_name;

    IF cur_cols IS NOT NULL AND cur_cols = idx_cols THEN
        SELECT CONCAT('[SKIP] index ', idx_name, ' already correct on ', tbl_name) AS result;
    ELSE
        IF cur_cols IS NOT NULL THEN
            SET @drop_sql = CONCAT('ALTER TABLE `', tbl_name, '` DROP INDEX `', idx_name, '`');
            PREPARE stmt FROM @drop_sql;
            EXECUTE stmt;
            DEALLOCATE PREPARE stmt;
        END IF;
        SET @add_sql = CONCAT('ALTER TABLE `', tbl_name, '` ADD UNIQUE INDEX `', idx_name, '` (', idx_cols, ')');
        PREPARE stmt FROM @add_sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
        SELECT CONCAT('[OK] unique index ', idx_name, ' on ', tbl_name, ' (', idx_cols, ')') AS result;
    END IF;
END //
DELIMITER ;

-- 与 V5_5 一致：软删除语义下唯一键必须带 deleted 列
CALL mes_v15_ensure_unique('proc_template',      'uk_template_code',      'template_code, deleted');
CALL mes_v15_ensure_unique('proc_parameter',     'uk_template_parameter', 'template_id, param_name, deleted');
CALL mes_v15_ensure_unique('wo_work_order',      'uk_order_no',           'order_no, deleted');
CALL mes_v15_ensure_unique('wo_work_report',     'uk_work_report',        'work_order_id, report_time, deleted');
CALL mes_v15_ensure_unique('dash_device_status', 'uk_device_code',        'device_code, deleted');
CALL mes_v15_ensure_unique('sys_user',           'uk_username',           'username, deleted');

-- 角色-权限关联表此前完全没有唯一约束，assignPermissions 传重复 id 会插入重复行
CALL mes_v15_ensure_unique('sys_role_permission', 'uk_role_permission', 'role_id, permission_id');

DROP PROCEDURE IF EXISTS mes_v15_ensure_unique;
