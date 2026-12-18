-- =====================================================
-- Virtual Path MES - Quality Module Init
-- Version: 3.0
-- Date: 2026-04-10
-- Description: 质量模块示例数据
--
-- =====================================================
-- 历史问题与本脚本的修复（务必阅读）
-- =====================================================
-- 1) 本脚本原本包含
--       DROP TABLE IF EXISTS qms_quality_record;
--       DROP TABLE IF EXISTS qms_traceability;
--       CREATE TABLE ...（另一套列定义）
--    这会导致两个严重后果：
--      a) 重复执行时销毁线上全部质检与追溯数据；
--      b) 用一套与 init.sql / Java 实体（Traceability、QualityRecord）
--         完全不兼容的列定义覆盖了正确的表结构，导致质量追溯功能报错。
--    例如旧 V3 的 qms_traceability 只有 work_order_no / product_name /
--    process_name / result / start_time / end_time，而实体需要的是
--    process_step / material_batch_no / equipment_id / operator_id /
--    param_snapshot / quality_result。
--
-- 2) 现已将建表职责收敛到 init.sql（权威 schema），本脚本只负责示例数据。
--    已执行过旧版 V3 的数据库，请执行 V15__fix_qms_schema_drift.sql 补齐列。
--
-- 3) 表结构以 init.sql 为准；本脚本可安全重复执行（NOT EXISTS 守卫）。
-- =====================================================

USE mes_db;

-- =====================================================
-- 示例质检记录（仅在表为空时插入）
-- 列与 init.sql 的 qms_quality_record 定义一致
-- =====================================================
INSERT INTO `qms_quality_record`
(`work_order_id`, `work_order_no`, `sn`, `check_type`, `check_result`, `defect_type`, `check_time`)
SELECT * FROM (
        SELECT 1 AS work_order_id, 'WO20260401001' AS work_order_no, 'SN00100001' AS sn, 'IPQC' AS check_type, 'PASSED'  AS check_result, NULL         AS defect_type, NOW() AS check_time
    UNION ALL SELECT 1, 'WO20260401001', 'SN00100002', 'IPQC', 'PASSED',  NULL,         NOW()
    UNION ALL SELECT 1, 'WO20260401001', 'SN00100003', 'IPQC', 'FAILED',  '外观划痕',    NOW()
    UNION ALL SELECT 1, 'WO20260401001', 'SN00100004', 'IPQC', 'PASSED',  NULL,         NOW()
    UNION ALL SELECT 1, 'WO20260401001', 'SN00100005', 'FQC', 'PASSED',  NULL,         NOW()
    UNION ALL SELECT 2, 'WO20260401002', 'SN00200001', 'IPQC', 'PASSED',  NULL,         NOW()
    UNION ALL SELECT 2, 'WO20260401002', 'SN00200002', 'IPQC', 'REWORK',  '尺寸偏差',    NOW()
) AS seed
WHERE NOT EXISTS (SELECT 1 FROM `qms_quality_record`);

-- =====================================================
-- 示例追溯记录（仅在表为空时插入）
-- 列与 init.sql 的 qms_traceability 定义一致
-- =====================================================
INSERT INTO `qms_traceability`
(`sn`, `work_order_id`, `process_step`, `material_batch_no`, `equipment_id`, `operator_id`, `param_snapshot`, `quality_result`)
SELECT * FROM (
        SELECT 'SN00100001' AS sn, 1 AS work_order_id, 'PROC001' AS process_step, 'BATCH-20260401' AS material_batch_no, 1 AS equipment_id, 1 AS operator_id, '{"temp":75,"speed":50}' AS param_snapshot, 'PASSED' AS quality_result
    UNION ALL SELECT 'SN00100002', 1, 'PROC001', 'BATCH-20260401', 1, 1, '{"temp":76,"speed":51}', 'PASSED'
    UNION ALL SELECT 'SN00100003', 1, 'PROC002', 'BATCH-20260401', 1, 1, '{"temp":92,"speed":48}', 'FAILED'
    UNION ALL SELECT 'SN00100004', 1, 'PROC001', 'BATCH-20260401', 1, 1, '{"temp":74,"speed":52}', 'PASSED'
) AS seed
WHERE NOT EXISTS (SELECT 1 FROM `qms_traceability`);
