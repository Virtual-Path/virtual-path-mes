-- =====================================================
-- BOM + 物料测试数据（V6_1）
--
-- 安全说明：
-- 1) 本脚本不使用任何硬编码的自增主键。所有外键均通过业务唯一键
--    （material_code / bom_code）子查询解析，因此在任意非空数据库上
--    重跑都不会把 BOM 明细挂到无关记录上。
--    （历史版本直接写死 id 1/4/5/10/11，配合 INSERT IGNORE 会在
--      material 已存在时静默跳过父行、却仍按字面量插入子行。）
-- 2) inventory.batch_no 固定为 'INIT-BATCH'，使唯一键
--    (material_id, warehouse, batch_no) 在重复执行时正确去重。
-- 3) 本脚本可安全重复执行。
-- =====================================================

USE mes_db;

INSERT IGNORE INTO material (material_code, material_name, material_type, unit, spec, default_price, min_stock, max_stock, status) VALUES
('RAW-001', '铝合金板材 A6061', 'RAW', '张', '1200x800x2mm', 85.00, 50, 500, 'ACTIVE'),
('RAW-002', '不锈钢板 SUS304', 'RAW', '张', '1000x600x1.5mm', 120.00, 30, 300, 'ACTIVE'),
('RAW-003', 'PC塑料颗粒', 'RAW', 'kg', '透明阻燃级', 28.50, 100, 2000, 'ACTIVE'),
('RAW-004', '铜线缆 0.5mm²', 'RAW', 'm', '纯铜镀锡', 3.20, 500, 10000, 'ACTIVE'),
('RAW-005', '电子芯片 MCU-001', 'RAW', '个', 'ARM Cortex-M4', 15.00, 200, 5000, 'ACTIVE'),
('半成品-001', 'CNC加工毛坯', 'SEMI', '件', 'A6061粗加工', 45.00, 20, 200, 'ACTIVE'),
('半成品-002', '喷涂半成品', 'SEMI', '件', '表面处理完成', 35.00, 10, 100, 'ACTIVE'),
('成品-001', '智能手机外壳 A款', 'FINISHED', '个', 'A6061 阳极氧化', 180.00, 100, 2000, 'ACTIVE'),
('成品-002', '智能手机外壳 B款', 'FINISHED', '个', 'SUS304 PVD镀膜', 220.00, 80, 1500, 'ACTIVE'),
('辅助-001', '切削液', 'SUPPLY', '桶', '20L/桶', 180.00, 5, 30, 'ACTIVE'),
('辅助-002', '砂纸 800目', 'SUPPLY', '张', '800目耐磨', 1.50, 200, 5000, 'ACTIVE');

-- BOM：product_id 同样按 material_code 解析
INSERT IGNORE INTO bom (bom_code, bom_name, product_id, product_quantity, version, status)
SELECT 'BOM-2026-001', '智能手机外壳A款 BOM V1.0', m.id, 1, 'V1.0', 'PUBLISHED'
FROM material m
WHERE m.material_code = '成品-001';

-- BOM 明细：bom_id 按 bom_code 解析，material_id 按 material_code 解析
-- bom_item 没有唯一键，不能用 INSERT IGNORE 做幂等：显式 NOT EXISTS 防重复
INSERT INTO bom_item (bom_id, material_id, quantity, unit, scrap_rate, sequence)
SELECT b.id, m.id, s.qty, s.unit, s.scrap_rate, s.sequence
FROM (
        SELECT 'BOM-2026-001' AS bom_code, 'RAW-001'   AS material_code, 0.5 AS qty, '张' AS unit, 3.00 AS scrap_rate, 10 AS sequence
    UNION ALL SELECT 'BOM-2026-001', 'RAW-004', 0.3, 'm',  1.00, 20
    UNION ALL SELECT 'BOM-2026-001', 'RAW-005', 2,   '个', 0.50, 30
    UNION ALL SELECT 'BOM-2026-001', '辅助-001', 0.02, '桶', 0.00, 40
    UNION ALL SELECT 'BOM-2026-001', '辅助-002', 2,    '张', 5.00, 50
) s
JOIN bom b      ON b.bom_code = s.bom_code
JOIN material m ON m.material_code = s.material_code
WHERE NOT EXISTS (
    SELECT 1 FROM bom_item bi
    WHERE bi.bom_id = b.id AND bi.material_id = m.id AND bi.deleted = 0
);

-- 库存：material_id 按 material_code 解析
INSERT IGNORE INTO inventory (material_id, warehouse, batch_no, quantity, locked_quantity)
SELECT m.id, '主仓库', 'INIT-BATCH', s.qty, 0
FROM (
        SELECT 'RAW-001'    AS material_code, 200  AS qty
    UNION ALL SELECT 'RAW-002',    150
    UNION ALL SELECT 'RAW-003',    500
    UNION ALL SELECT 'RAW-004',    3000
    UNION ALL SELECT 'RAW-005',    2000
    UNION ALL SELECT '半成品-001', 50
    UNION ALL SELECT '半成品-002', 30
    UNION ALL SELECT '成品-001',   500
    UNION ALL SELECT '成品-002',   300
    UNION ALL SELECT '辅助-001',   15
    UNION ALL SELECT '辅助-002',   1000
) s
JOIN material m ON m.material_code = s.material_code;

-- 库存交易种子：material_id 按 material_code 解析；
-- NOT EXISTS 保证重复执行不产生重复流水
INSERT INTO inventory_transaction (transaction_no, material_id, transaction_type, quantity, balance_after, remark)
SELECT t.transaction_no, m.id, t.transaction_type, t.quantity, t.balance_after, t.remark
FROM (
        SELECT 'TX-20260727-0001' AS transaction_no, 'RAW-001'    AS material_code, 'RECEIVE' AS transaction_type, 200  AS quantity, 200  AS balance_after, '初始入库' AS remark
    UNION ALL SELECT 'TX-20260727-0002', 'RAW-002',    'RECEIVE', 150,  150,  '初始入库'
    UNION ALL SELECT 'TX-20260727-0003', 'RAW-003',    'RECEIVE', 500,  500,  '初始入库'
    UNION ALL SELECT 'TX-20260727-0004', 'RAW-004',    'RECEIVE', 3000, 3000, '初始入库'
    UNION ALL SELECT 'TX-20260727-0005', 'RAW-005',    'RECEIVE', 2000, 2000, '初始入库'
    UNION ALL SELECT 'TX-20260727-0006', '成品-001',   'RECEIVE', 500,  500,  '初始入库'
    UNION ALL SELECT 'TX-20260727-0007', '成品-002',   'RECEIVE', 300,  300,  '初始入库'
    UNION ALL SELECT 'TX-20260727-0008', '辅助-001',   'RECEIVE', 15,   15,   '初始入库'
) t
JOIN material m ON m.material_code = t.material_code
WHERE NOT EXISTS (SELECT 1 FROM inventory_transaction it WHERE it.transaction_no = t.transaction_no);
