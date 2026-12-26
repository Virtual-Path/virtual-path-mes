-- ============================================================
-- Virtual Path MES - 数据库初始化脚本（权威 schema）
--
-- 重要说明
-- --------
-- 本文件人工维护并与迁移链保持同步，已在 MySQL 8.0.33 上对比验证：
-- 全新导入本文件，与「旧版 init.sql + V2 ~ V20 全量迁移链」两条路径
-- 最终得到的表结构、列定义与索引（information_schema.COLUMNS / STATISTICS /
-- TABLES）**完全一致**。
--
-- 历史问题（本文件已修复，请勿回退）
--   1) 旧 init.sql 的 uk_order_no / uk_template_code / uk_device_code
--      是单列唯一键，且缺少 uk_template_parameter / uk_work_report，
--      而 V5_5 会把它们改成 (col, deleted) 复合键——导致全新安装与
--      升级安装的约束不同（软删除后无法重建同码记录）。
--   2) 旧 V3__init_quality.sql 用 DROP TABLE + 另一套列定义覆盖质量表，
--      与 Traceability / QualityRecord 实体不兼容，导致升级路径质量追溯报错。
--   3) sys_role_permission 此前没有任何唯一约束。
--   以上三点均已在本 schema 中统一，详见 V15__fix_qms_schema_drift.sql。
--
-- 使用方式
-- --------
--   mysql -uroot -p --default-character-set=utf8mb4 mes_db < sql/init.sql
--
-- 升级既有数据库请勿重跑本文件，改按 V2 ~ V20 顺序执行迁移。
-- 注意：本文件仅用于全新部署，包含 DROP TABLE IF EXISTS，重复执行会清空全部业务数据。
-- ============================================================

USE mes_db;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

DROP TABLE IF EXISTS `ai_analysis_history`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_analysis_history` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'default' COMMENT '用户ID',
  `device_code` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备编码',
  `device_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `analysis_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '分析类型: spc/energy/capacity/llm',
  `result_data` json DEFAULT NULL COMMENT '分析结果 (JSON)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_type` (`analysis_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 分析历史记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `ai_chat_conversations`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_chat_conversations` (
  `id` varchar(36) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对话ID (UUID)',
  `user_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'default' COMMENT '用户ID',
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '新对话' COMMENT '对话标题（自动截取首条消息）',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除: 0-未删除 1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_update_time` (`update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 对话记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `ai_chat_messages`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_chat_messages` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `conversation_id` varchar(36) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '所属对话ID',
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '角色: user / assistant',
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '消息内容 (Markdown)',
  `steps` json DEFAULT NULL COMMENT 'Agent 执行步骤 (JSON)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_conversation_id` (`conversation_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 消息记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `bom`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `bom` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `bom_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'BOM编号',
  `bom_name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'BOM名称',
  `product_id` bigint NOT NULL COMMENT '成品物料ID',
  `product_quantity` decimal(12,2) NOT NULL DEFAULT '1.00' COMMENT '成品数量',
  `version` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'V1.0' COMMENT '版本',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT '状态: DRAFT/VALIDATED/PUBLISHED/RELEASED',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT 'BOM描述',
  `deleted` tinyint DEFAULT '0' COMMENT '逻辑删除: 0-未删除 1-已删除',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_by` bigint DEFAULT NULL COMMENT '创建人ID',
  `update_by` bigint DEFAULT NULL COMMENT '更新人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bom_code` (`bom_code`,`deleted`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='BOM物料清单表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `bom_item`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `bom_item` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `bom_id` bigint NOT NULL COMMENT 'BOM ID',
  `material_id` bigint NOT NULL COMMENT '物料ID',
  `quantity` decimal(12,4) NOT NULL COMMENT '用量',
  `unit` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '单位',
  `scrap_rate` decimal(5,2) DEFAULT '0.00' COMMENT '损耗率(%)',
  `sequence` int DEFAULT '0' COMMENT '工序顺序',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `deleted` tinyint DEFAULT '0' COMMENT '逻辑删除: 0-未删除 1-已删除',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_bom_id` (`bom_id`),
  KEY `idx_material_id` (`material_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='BOM明细表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dash_alarm_event`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dash_alarm_event` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `alarm_code` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '告警编码',
  `message` text COLLATE utf8mb4_unicode_ci COMMENT '告警消息',
  `level` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT 'WARNING' COMMENT '告警级别: CRITICAL/WARNING/INFO',
  `alarm_type` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '告警类型',
  `device_code` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备编码',
  `device_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `status` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/ACKNOWLEDGED/RESOLVED',
  `occurrence_time` datetime DEFAULT NULL COMMENT '发生时间',
  `ack_time` datetime DEFAULT NULL COMMENT '确认时间',
  `ack_user` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '确认人',
  `resolve_time` datetime DEFAULT NULL COMMENT '解决时间',
  `resolve_user` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '解决人',
  `remarks` text COLLATE utf8mb4_unicode_ci COMMENT '备注',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  KEY `idx_device_code` (`device_code`),
  KEY `idx_status` (`status`),
  KEY `idx_occurrence_time` (`occurrence_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='告警事件表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dash_device_status`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dash_device_status` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `device_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '设备编码',
  `device_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `device_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备类型',
  `protocol` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Access protocol: MQTT/MODBUS_TCP/OPC_UA/SECS_GEM/HTTP',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '状态: ONLINE/OFFLINE/MAINTENANCE/ALARM',
  `temperature` double DEFAULT NULL COMMENT '温度',
  `speed` double DEFAULT NULL COMMENT '速度',
  `last_heartbeat` datetime DEFAULT NULL COMMENT '最后心跳时间',
  `workstation_id` bigint DEFAULT NULL COMMENT '工位ID',
  `production_line_id` bigint DEFAULT NULL COMMENT '生产线ID',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_device_code` (`device_code`,`deleted`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='设备状态表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dash_oee_data`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dash_oee_data` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `device_id` bigint DEFAULT NULL COMMENT '设备ID',
  `date_hour` varchar(13) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '小时(yyyy-MM-dd-HH)',
  `available_time` bigint DEFAULT '0' COMMENT '可用时间(毫秒)',
  `run_time` bigint DEFAULT '0' COMMENT '运行时间(毫秒)',
  `downtime` bigint DEFAULT '0' COMMENT '停机时间(毫秒)',
  `total_products` int DEFAULT '0' COMMENT '总产量',
  `good_products` int DEFAULT '0' COMMENT '良品数',
  `defective_products` int DEFAULT '0' COMMENT '不良数',
  `ideal_cycle_time` double DEFAULT NULL COMMENT '理想周期时间',
  `oee` double DEFAULT NULL COMMENT 'OEE',
  `availability` double DEFAULT NULL COMMENT '可用率',
  `performance` double DEFAULT NULL COMMENT '性能率',
  `quality` double DEFAULT NULL COMMENT '质量率',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  KEY `idx_device_date_hour` (`device_id`,`date_hour`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='OEE数据表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dash_production_stats`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dash_production_stats` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `stat_date` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '统计日期(yyyy-MM-dd)',
  `workstation_id` bigint DEFAULT NULL COMMENT '工位ID',
  `work_order_id` bigint DEFAULT NULL COMMENT '工单ID',
  `plan_quantity` int DEFAULT '0' COMMENT '计划数量',
  `completed_quantity` int DEFAULT '0' COMMENT '完成数量',
  `qualified_quantity` int DEFAULT '0' COMMENT '合格数量',
  `defective_quantity` int DEFAULT '0' COMMENT '不合格数量',
  `oee_rate` double DEFAULT NULL COMMENT 'OEE',
  `availability_rate` double DEFAULT NULL COMMENT '可用率',
  `performance_rate` double DEFAULT NULL COMMENT '性能率',
  `quality_rate` double DEFAULT NULL COMMENT '质量率',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  KEY `idx_stat_date` (`stat_date`)
) ENGINE=InnoDB AUTO_INCREMENT=15 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='生产统计表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `inventory`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `inventory` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `material_id` bigint NOT NULL COMMENT '物料ID',
  `warehouse` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT '主仓库' COMMENT '仓库',
  `batch_no` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '批次号',
  `quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '当前数量',
  `locked_quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '锁定数量',
  `available_quantity` decimal(12,2) GENERATED ALWAYS AS ((`quantity` - `locked_quantity`)) STORED COMMENT '可用数量',
  `last_transaction_time` datetime DEFAULT NULL COMMENT '最后交易时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_material_warehouse` (`material_id`,`warehouse`,`batch_no`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='当前库存表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `inventory_transaction`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `inventory_transaction` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `transaction_no` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '交易编号',
  `material_id` bigint NOT NULL COMMENT '物料ID',
  `transaction_type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '类型: RECEIVE/ISSUE/TRANSFER/ADJUST/RETURN',
  `quantity` decimal(12,2) NOT NULL COMMENT '数量(正:入库,负:出库)',
  `balance_after` decimal(12,2) NOT NULL COMMENT '交易后结存',
  `batch_no` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '批次号',
  `reference_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联类型: WORK_ORDER/BOM/QC/ADJUST',
  `reference_id` bigint DEFAULT NULL COMMENT '关联ID',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_by` bigint DEFAULT NULL COMMENT '创建人ID',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_material_id` (`material_id`),
  KEY `idx_transaction_no` (`transaction_no`),
  KEY `idx_batch_no` (`batch_no`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存交易记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `material`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `material` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `material_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '物料编码',
  `material_name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '物料名称',
  `material_type` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '物料类型: RAW/SEMI/FINISHED/SUPPLY',
  `unit` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '个' COMMENT '单位',
  `spec` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '规格型号',
  `default_price` decimal(12,2) DEFAULT '0.00' COMMENT '默认单价',
  `min_stock` decimal(12,2) DEFAULT '0.00' COMMENT '最低库存',
  `max_stock` decimal(12,2) DEFAULT '0.00' COMMENT '最高库存',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/INACTIVE',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '物料描述',
  `deleted` tinyint DEFAULT '0' COMMENT '逻辑删除: 0-未删除 1-已删除',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_material_code` (`material_code`,`deleted`)
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='物料主数据表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `mes_production_line`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mes_production_line` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `line_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '生产线编码',
  `line_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '生产线名称',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'NORMAL' COMMENT '状态: NORMAL/STOPPED',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_line_code` (`line_code`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='生产线表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `mes_shift`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mes_shift` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `shift_code` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '班次编码: DAY/NIGHT',
  `shift_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '班次名称',
  `start_time` time NOT NULL COMMENT '开始时间',
  `end_time` time NOT NULL COMMENT '结束时间',
  `is_work` tinyint NOT NULL DEFAULT '1' COMMENT '是否排产可用: 1是 0否',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shift_code` (`shift_code`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='排产班次表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `mes_work_calendar`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mes_work_calendar` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `work_date` date NOT NULL COMMENT '日期',
  `is_workday` tinyint NOT NULL DEFAULT '1' COMMENT '是否工作日: 1是 0否',
  `remark` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注(如节假日)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_work_date` (`work_date`)
) ENGINE=InnoDB AUTO_INCREMENT=64 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='排产工作日历';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `mes_workstation`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mes_workstation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `workstation_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '工位编码',
  `workstation_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '工位名称',
  `production_line_id` bigint DEFAULT NULL COMMENT '生产线ID',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'IDLE' COMMENT '状态: IDLE/RUNNING/STOPPED',
  `capacity_per_hour` int NOT NULL DEFAULT '100' COMMENT '每小时产能(件)',
  `is_bottleneck` tinyint NOT NULL DEFAULT '0' COMMENT '是否瓶颈设备',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_workstation_code` (`workstation_code`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工位表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `proc_parameter`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `proc_parameter` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `template_id` bigint NOT NULL COMMENT '模板ID',
  `param_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '参数名称',
  `param_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '参数编码',
  `param_value` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '默认值',
  `min_value` double DEFAULT NULL COMMENT '最小值',
  `max_value` double DEFAULT NULL COMMENT '最大值',
  `unit` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '单位',
  `sort_order` int DEFAULT '0' COMMENT '排序',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_template_parameter` (`template_id`,`param_name`,`deleted`),
  KEY `idx_template_id` (`template_id`)
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工艺参数表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `proc_step`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `proc_step` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `template_id` bigint NOT NULL COMMENT '模板ID',
  `step_no` int NOT NULL DEFAULT '1' COMMENT '工序序号',
  `step_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '工序名称',
  `step_desc` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '工序描述',
  `duration_min` int DEFAULT NULL COMMENT '标准工时(分钟)',
  `sequence` int NOT NULL DEFAULT '1' COMMENT '执行顺序',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_template_id` (`template_id`)
) ENGINE=InnoDB AUTO_INCREMENT=32 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工艺工序步骤表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `proc_template`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `proc_template` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `template_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模板名称',
  `template_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模板编码',
  `product_model` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '适用产品型号',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'DRAFT' COMMENT '状态: DRAFT/PUBLISHED',
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '描述',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_template_code` (`template_code`,`deleted`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工艺模板表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `qms_quality_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `qms_quality_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `work_order_id` bigint NOT NULL COMMENT '工单ID',
  `work_order_no` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '工单编号',
  `sn` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '序列号',
  `device_id` bigint DEFAULT NULL COMMENT '设备ID',
  `workstation_id` bigint DEFAULT NULL COMMENT '工位ID',
  `operator_id` bigint DEFAULT NULL COMMENT '操作员ID',
  `check_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '质检类型: IPQC/FQC/OQC',
  `check_result` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '质检结果: PASSED/FAILED/REWORK',
  `defect_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '缺陷类型',
  `defect_desc` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '缺陷描述',
  `check_time` datetime NOT NULL COMMENT '质检时间',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  KEY `idx_work_order_id` (`work_order_id`),
  KEY `idx_sn` (`sn`),
  KEY `idx_check_time` (`check_time`)
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='质检记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `qms_traceability`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `qms_traceability` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `sn` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '序列号',
  `work_order_id` bigint NOT NULL COMMENT '工单ID',
  `process_step` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '工序步骤',
  `material_batch_no` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '物料批次号',
  `equipment_id` bigint DEFAULT NULL COMMENT '设备ID',
  `operator_id` bigint DEFAULT NULL COMMENT '操作员ID',
  `param_snapshot` text COLLATE utf8mb4_unicode_ci COMMENT '参数快照(JSON)',
  `quality_result` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '质量结果',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  KEY `idx_sn` (`sn`),
  KEY `idx_work_order_id` (`work_order_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='追溯数据表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_api_token`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_api_token` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Token display name',
  `token_prefix` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Token prefix for identification',
  `token_hash` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SHA-256 hex digest of the raw token',
  `scopes` varchar(1000) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Comma-separated permission codes',
  `owner_user_id` bigint NOT NULL COMMENT 'Owner / creator user ID',
  `expires_at` datetime NOT NULL COMMENT 'Expiration time',
  `revoked_at` datetime DEFAULT NULL COMMENT 'Revocation time (NULL means active)',
  `last_used_at` datetime DEFAULT NULL COMMENT 'Last usage time',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  `deleted` int DEFAULT '0' COMMENT 'Logical delete flag',
  `version` int DEFAULT '0' COMMENT 'Optimistic lock version',
  `deleted_time` datetime DEFAULT NULL COMMENT 'Deletion time',
  `deleted_by` bigint DEFAULT NULL COMMENT 'Deleted by user ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_api_token_hash` (`token_hash`),
  KEY `idx_api_token_owner` (`owner_user_id`),
  KEY `idx_api_token_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Scoped API tokens';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_audit_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `actor_user_id` bigint DEFAULT NULL COMMENT 'Actor user ID (owner for API tokens)',
  `actor_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Actor display name / token name',
  `actor_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'USER' COMMENT 'Actor type: USER / API_TOKEN / SYSTEM / ANONYMOUS',
  `action` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Action code, e.g. auth.login / api_token.create',
  `resource_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Resource type',
  `resource_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Resource identifier',
  `result` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'SUCCESS' COMMENT 'Result: SUCCESS / FAILURE / DENIED',
  `correlation_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Correlation / trace ID',
  `ip_address` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Client IP address',
  `detail` text COLLATE utf8mb4_unicode_ci COMMENT 'Sanitized JSON metadata (never secrets or passwords)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Event time',
  PRIMARY KEY (`id`),
  KEY `idx_audit_action_time` (`action`, `create_time`),
  KEY `idx_audit_actor` (`actor_user_id`, `create_time`),
  KEY `idx_audit_resource` (`resource_type`, `resource_id`),
  KEY `idx_audit_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Append-only audit log';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_outbox_event`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_outbox_event` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `event_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Unique event UUID',
  `event_type` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Dot-separated event type, e.g. workorder.created',
  `aggregate_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Aggregate type',
  `aggregate_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Aggregate identifier',
  `correlation_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Correlation ID',
  `envelope` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Canonical event envelope JSON',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / PUBLISHED / FAILED',
  `retry_count` int NOT NULL DEFAULT 0 COMMENT 'Dispatch retry count',
  `next_retry_at` datetime DEFAULT NULL COMMENT 'Next dispatch attempt time',
  `published_at` datetime DEFAULT NULL COMMENT 'Fan-out completed time',
  `last_error` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Last dispatch error',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_outbox_event_id` (`event_id`),
  KEY `idx_outbox_status_next` (`status`, `next_retry_at`),
  KEY `idx_outbox_type` (`event_type`),
  KEY `idx_outbox_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Transactional outbox events';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_webhook_subscription`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_webhook_subscription` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Subscription name',
  `url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target HTTPS/HTTP endpoint',
  `event_types` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '*' COMMENT 'Comma-separated event types or *',
  `secret` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'HMAC signing secret',
  `active` tinyint NOT NULL DEFAULT 1 COMMENT '1 active, 0 disabled',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Description',
  `create_by` bigint DEFAULT NULL COMMENT 'Creator user ID',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  `deleted` int NOT NULL DEFAULT 0 COMMENT 'Logical delete flag',
  PRIMARY KEY (`id`),
  KEY `idx_webhook_sub_active` (`active`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Webhook subscriptions';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_webhook_delivery`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_webhook_delivery` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `subscription_id` bigint NOT NULL COMMENT 'Subscription ID',
  `outbox_event_id` bigint DEFAULT NULL COMMENT 'Outbox event ID',
  `event_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Event UUID',
  `event_type` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Event type',
  `url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target URL snapshot',
  `request_body` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Canonical envelope JSON sent',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS / FAILED / DEAD',
  `attempt` int NOT NULL DEFAULT 0 COMMENT 'Attempts made',
  `max_attempts` int NOT NULL DEFAULT 5 COMMENT 'Maximum attempts before DEAD',
  `http_status` int DEFAULT NULL COMMENT 'Last HTTP status code',
  `error_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Last error message',
  `next_retry_at` datetime DEFAULT NULL COMMENT 'Next retry time',
  `last_attempt_at` datetime DEFAULT NULL COMMENT 'Last attempt time',
  `delivered_at` datetime DEFAULT NULL COMMENT 'Successful delivery time',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  KEY `idx_webhook_delivery_due` (`status`, `next_retry_at`),
  KEY `idx_webhook_delivery_sub` (`subscription_id`, `create_time`),
  KEY `idx_webhook_delivery_event` (`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Webhook delivery history';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_user_permission`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_user_permission` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `user_id` bigint NOT NULL COMMENT 'User ID',
  `permission_code` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Permission code from sys_permission',
  `effect` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ALLOW' COMMENT 'ALLOW / DENY',
  `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Reason or note',
  `create_by` bigint DEFAULT NULL COMMENT 'Granted by user ID',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_permission` (`user_id`, `permission_code`),
  KEY `idx_user_permission_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Per-user permission overrides';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `ai_maintenance_proposal`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_maintenance_proposal` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `device_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device code',
  `device_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Device name',
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Proposal title',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT 'Finding / reason',
  `severity` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'MEDIUM' COMMENT 'LOW / MEDIUM / HIGH',
  `suggested_action` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Suggested maintenance action',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED',
  `work_order_id` bigint DEFAULT NULL COMMENT 'Created maintenance work order ID',
  `create_by` bigint DEFAULT NULL COMMENT 'Creator user ID',
  `decided_by` bigint DEFAULT NULL COMMENT 'Approver / rejector user ID',
  `decided_at` datetime DEFAULT NULL COMMENT 'Decision time',
  `decision_remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Decision remark',
  `deleted` int DEFAULT '0' COMMENT 'Logical delete flag',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  KEY `idx_maint_proposal_status` (`status`, `create_time`),
  KEY `idx_maint_proposal_device` (`device_code`),
  KEY `idx_maint_proposal_wo` (`work_order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Predictive maintenance proposals';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `twin_point_binding`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `twin_point_binding` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `device_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device code (dash_device_status.device_code) or * for any device',
  `point_key` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Telemetry point key, e.g. holding:40001 / db:1:0 / mqtt:speed / temperature',
  `model_instance_id` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '3D twin model instance id (scenario station id)',
  `property` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Target model property: state / runState / speed / temperature / utilization ...',
  `value_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'number' COMMENT 'Value type: number / boolean / string / enum',
  `mapping` json DEFAULT NULL COMMENT 'Mapping spec: {scale, offset, enumMap, bitIndex, min, max, enumDefault, ...}',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1 enabled / 0 disabled',
  `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Remark',
  `deleted` int DEFAULT '0' COMMENT 'Logical delete flag (kept 0; CRUD uses physical delete)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_twin_binding_point` (`device_id`,`point_key`,`model_instance_id`,`property`),
  KEY `idx_twin_binding_device` (`device_id`,`enabled`),
  KEY `idx_twin_binding_model` (`model_instance_id`),
  KEY `idx_twin_binding_property` (`property`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PLC / telemetry point to 3D twin model property bindings';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dispatch_batch`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dispatch_batch` (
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
  KEY `idx_dispatch_batch_status` (`status`,`created_at`),
  KEY `idx_dispatch_batch_scenario` (`scenario_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Parameter dispatch batches';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dispatch_command`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dispatch_command` (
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
  KEY `idx_dispatch_command_batch` (`batch_id`,`id`),
  KEY `idx_dispatch_command_device` (`device_id`,`address`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Parameter dispatch commands';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `dispatch_whitelist`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dispatch_whitelist` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `device_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Device id the rule applies to',
  `address_pattern` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Exact address or prefix pattern ending with *',
  `data_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '*' COMMENT 'Allowed data type, * = any',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1 = enabled, 0 = disabled',
  `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Remark',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dispatch_whitelist_device_pattern` (`device_id`,`address_pattern`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Writable point whitelist for parameter dispatch';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `exception_rule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exception_rule` (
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
  KEY `idx_exception_rule_enabled_priority` (`enabled`,`priority`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Exception grading rules';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `exception_case`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exception_case` (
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
  KEY `idx_exception_case_status` (`status`,`created_at`),
  KEY `idx_exception_case_level` (`level`),
  KEY `idx_exception_case_device` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Exception grading cases';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_menu`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_menu` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `menu_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '菜单名称',
  `menu_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '菜单编码',
  `parent_id` bigint DEFAULT '0' COMMENT '父菜单ID',
  `path` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '路由路径',
  `component` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '组件路径',
  `icon` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '图标',
  `sort` int DEFAULT '0' COMMENT '排序',
  `visible` int DEFAULT '1' COMMENT '是否可见: 1-是 0-否',
  `status` int DEFAULT '1' COMMENT '状态: 1-启用 0-禁用',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_menu_code` (`menu_code`)
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菜单表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_permission`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_permission` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `permission_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '权限名称',
  `permission_code` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '权限编码',
  `permission_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '权限类型: MENU/BUTTON/API',
  `parent_id` bigint DEFAULT '0' COMMENT '父权限ID',
  `path` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '路由路径',
  `icon` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '图标',
  `sort` int DEFAULT '0' COMMENT '排序',
  `status` int DEFAULT '1' COMMENT '状态: 1-启用 0-禁用',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_permission_code` (`permission_code`)
) ENGINE=InnoDB AUTO_INCREMENT=48 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='权限表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_role`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_role` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `role_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '角色名称',
  `role_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '角色编码',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '角色描述',
  `sort` int DEFAULT '0' COMMENT '排序',
  `status` int DEFAULT '1' COMMENT '状态: 1-启用 0-禁用',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_role_permission`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_role_permission` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `role_id` bigint NOT NULL COMMENT '角色ID',
  `permission_id` bigint NOT NULL COMMENT '权限ID',
  `sort` int DEFAULT '0' COMMENT '排序',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_permission` (`role_id`,`permission_id`),
  KEY `idx_role_id` (`role_id`),
  KEY `idx_permission_id` (`permission_id`)
) ENGINE=InnoDB AUTO_INCREMENT=77 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色权限关联表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `sys_user`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `username` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户名',
  `password` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密码',
  `real_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '真实姓名',
  `nickname` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '昵称',
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号',
  `email` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '邮箱',
  `avatar` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像URL',
  `settings` text COLLATE utf8mb4_unicode_ci COMMENT '个人设置JSON（主题/通知偏好）',
  `employee_no` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '员工编号',
  `department` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '部门',
  `position` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '岗位',
  `manager_id` bigint DEFAULT NULL COMMENT '直接上级ID',
  `hire_date` date DEFAULT NULL COMMENT '入职日期',
  `status` int DEFAULT '1' COMMENT '状态: 1-在职 0-离职',
  `role` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'USER' COMMENT '角色: ADMIN/USER/MANAGER',
  `role_id` bigint DEFAULT NULL COMMENT '角色ID(关联sys_role)',
  `token_version` int NOT NULL DEFAULT '0' COMMENT 'Token版本号(改密/禁用后递增使旧Token失效)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除: 0-未删除 1-已删除',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_employee_no` (`employee_no`),
  UNIQUE KEY `uk_username` (`username`,`deleted`),
  KEY `idx_role_id` (`role_id`)
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `wo_schedule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wo_schedule` (
  `id` bigint NOT NULL COMMENT '主键(雪花)',
  `work_order_id` bigint NOT NULL COMMENT '工单ID',
  `step_id` bigint DEFAULT NULL COMMENT '工序ID(proc_step)',
  `step_no` int NOT NULL DEFAULT '1' COMMENT '工序序号',
  `step_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '工序名称',
  `workstation_id` bigint NOT NULL COMMENT '设备ID',
  `duration_min` int NOT NULL DEFAULT '60' COMMENT '计划工时(分钟)',
  `planned_start` datetime NOT NULL COMMENT '计划开始',
  `planned_end` datetime NOT NULL COMMENT '计划结束',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '同设备内顺序',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PLANNED' COMMENT '排产状态: PLANNED-已排产 FROZEN-已冻结 RELEASED-已下发 HOLD-挂起',
  `bottleneck` tinyint NOT NULL DEFAULT '0' COMMENT '是否瓶颈工序',
  `operator_id` bigint DEFAULT NULL COMMENT '排产人',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_work_order` (`work_order_id`),
  KEY `idx_workstation` (`workstation_id`),
  KEY `idx_plan_time` (`planned_start`,`planned_end`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='排产明细表(工序级)';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `wo_schedule_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wo_schedule_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `work_order_id` bigint DEFAULT NULL COMMENT '工单ID',
  `schedule_id` bigint DEFAULT NULL COMMENT '排产明细ID',
  `action` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作: AUTO_PLAN/REPLAN/MOVE/SWAP/RESIZE/FREEZE/UNFREEZE/RELEASE/HOLD/UNDO/ASSIGN/UNASSIGN',
  `action_desc` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作描述',
  `before_json` text COLLATE utf8mb4_unicode_ci COMMENT '操作前快照',
  `after_json` text COLLATE utf8mb4_unicode_ci COMMENT '操作后快照',
  `operator_id` bigint DEFAULT NULL COMMENT '操作人',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_work_order` (`work_order_id`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='排产变更日志';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `wo_work_order`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wo_work_order` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `order_no` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '工单编号',
  `product_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '产品名称',
  `product_model` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '产品型号',
  `plan_quantity` int NOT NULL COMMENT '计划数量',
  `completed_quantity` int DEFAULT '0' COMMENT '已完成数量',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '状态: CREATED/ISSUED/IN_PRODUCTION/PENDING_QC/COMPLETED/CLOSED',
  `workstation_id` bigint DEFAULT NULL COMMENT '工位ID',
  `process_template_id` bigint DEFAULT NULL COMMENT '工艺模板ID',
  `product_id` bigint DEFAULT NULL COMMENT '产品物料ID',
  `bom_id` bigint DEFAULT NULL COMMENT 'BOM ID',
  `finished_stock_posted` tinyint NOT NULL DEFAULT '0' COMMENT '完工成品是否已入库: 1是 0否',
  `priority` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'MEDIUM' COMMENT '优先级: LOW/MEDIUM/HIGH',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排产顺序(同设备内,0表示未排产)',
  `planned_start_time` datetime DEFAULT NULL COMMENT '计划开始时间',
  `planned_end_time` datetime DEFAULT NULL COMMENT '计划结束时间',
  `actual_start_time` datetime DEFAULT NULL COMMENT '实际开始时间',
  `actual_end_time` datetime DEFAULT NULL COMMENT '实际结束时间',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_by` bigint DEFAULT NULL COMMENT '创建人ID',
  `issue_by` bigint DEFAULT NULL COMMENT '下发人ID',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`,`deleted`),
  KEY `idx_status` (`status`),
  KEY `idx_create_time` (`create_time`),
  KEY `idx_wo_product_id` (`product_id`),
  KEY `idx_wo_bom_id` (`bom_id`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工单表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `wo_material_issue`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wo_material_issue` (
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `wo_work_report`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wo_work_report` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `work_order_id` bigint NOT NULL COMMENT '工单ID',
  `device_id` bigint DEFAULT NULL COMMENT '设备ID',
  `operator_id` bigint DEFAULT NULL COMMENT '操作员ID',
  `report_quantity` int NOT NULL COMMENT '报工数量',
  `qualified_quantity` int DEFAULT NULL COMMENT '合格数量',
  `defective_quantity` int DEFAULT '0' COMMENT '不合格数量',
  `report_time` datetime NOT NULL COMMENT '报工时间',
  `sn_start` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '序列号起始',
  `sn_end` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '序列号结束',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `audit_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'APPROVED' COMMENT '审核状态: PENDING/APPROVED/REJECTED',
  `audit_remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审核意见',
  `audit_by` bigint DEFAULT NULL COMMENT '审核人ID',
  `audit_time` datetime DEFAULT NULL COMMENT '审核时间',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int DEFAULT '0' COMMENT '逻辑删除',
  `version` int DEFAULT '0' COMMENT '乐观锁版本号',
  `deleted_time` datetime DEFAULT NULL COMMENT '删除时间',
  `deleted_by` bigint DEFAULT NULL COMMENT '删除人ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_work_report` (`work_order_id`,`report_time`,`deleted`),
  KEY `idx_work_order_id` (`work_order_id`),
  KEY `idx_report_time` (`report_time`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='报工记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

-- ============================================================
-- 基础数据与示例数据
-- ============================================================

-- ============================================================
-- Migration marker (used by V10_1 one-time demo migration)
-- ============================================================

DROP TABLE IF EXISTS `schema_migration_marker`;
CREATE TABLE `schema_migration_marker` (
  `migration` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库迁移标记表';

INSERT INTO `schema_migration_marker` (`migration`) VALUES ('V10_1'), ('V20'), ('V21'), ('V22'), ('V23'), ('V24'), ('V25'), ('V26'), ('V27'), ('V28'), ('V29');

-- ============================================================
-- V29 (M6): parameter dispatch whitelist + exception grading rule seeds
-- ============================================================
INSERT INTO `dispatch_whitelist` (`device_id`, `address_pattern`, `data_type`, `enabled`, `remark`) VALUES
('line-mes-01', 'holding:*', '*', 1, 'Demo: allow all holding registers on the MES demo line device'),
('line-mes-01', 'coil:*', '*', 1, 'Demo: allow all coils on the MES demo line device'),
('PLC-01', 'holding:*', '*', 1, 'Demo: allow all holding registers on PLC-01'),
('PLC-01', 'coil:*', '*', 1, 'Demo: allow all coils on PLC-01'),
('PLC-01', 'holding:400*', 'UInt16', 1, 'Demo: prefix whitelist for 400xx holding registers'),
('scn_inspection_line', 'holding:*', '*', 1, 'Demo: allow holding registers for the inspection line reference scenario'),
('scn_machining_cell', 'holding:*', '*', 1, 'Demo: allow holding registers for the machining cell reference scenario');

INSERT INTO `exception_rule` (`id`, `name`, `priority`, `enabled`, `condition_json`, `level`, `action_config`) VALUES
(1, 'Critical device alarm auto-resolve', 100, 1, '{"alarmLevel":"CRITICAL","source":"device"}', 'AUTO_RESOLVE', '{"notify":true,"markDegraded":false,"createMaintenanceProposal":false}'),
(2, 'Device fault -> degrade operation', 80, 1, '{"deviceStatus":"FAULT"}', 'DEGRADE', '{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}'),
(3, 'Quality defect rate above 5% -> degrade', 60, 1, '{"qualityDefectRateGt":0.05}', 'DEGRADE', '{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}'),
(4, 'Order delay above 30 min -> manual handling', 40, 1, '{"delayMinutesGt":30}', 'MANUAL', '{"notify":true,"markDegraded":false,"createMaintenanceProposal":true}');

INSERT INTO `bom` (`id`, `bom_code`, `bom_name`, `product_id`, `product_quantity`, `version`, `status`, `description`, `deleted`, `create_time`, `update_time`, `create_by`, `update_by`) VALUES (1,'BOM-2026-001','智能手机外壳A款 BOM V1.0',8,1.00,'V1.0','PUBLISHED',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL);
INSERT INTO `bom_item` (`id`, `bom_id`, `material_id`, `quantity`, `unit`, `scrap_rate`, `sequence`, `remark`, `deleted`, `create_time`) VALUES (1,1,1,0.5000,'张',3.00,10,NULL,0,'2026-10-10 07:24:42'),(2,1,4,0.3000,'m',1.00,20,NULL,0,'2026-10-10 07:24:42'),(3,1,5,2.0000,'个',0.50,30,NULL,0,'2026-10-10 07:24:42'),(4,1,10,0.0200,'桶',0.00,40,NULL,0,'2026-10-10 07:24:42'),(5,1,11,2.0000,'张',5.00,50,NULL,0,'2026-10-10 07:24:42');
INSERT INTO `dash_device_status` (`id`, `device_code`, `device_name`, `device_type`, `status`, `temperature`, `speed`, `last_heartbeat`, `workstation_id`, `production_line_id`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'DEV-001','CNC加工中心A1',NULL,'ONLINE',45.2,1200,'2026-10-10 07:24:39',1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,'DEV-002','CNC加工中心A2',NULL,'ONLINE',42.8,1150,'2026-10-10 07:24:39',2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,'DEV-003','CNC加工中心B1',NULL,'ONLINE',48.5,1180,'2026-10-10 07:24:39',3,2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,'DEV-004','CNC加工中心B2',NULL,'OFFLINE',25,0,'2026-10-10 07:24:39',4,2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,'DEV-005','自动组装线A',NULL,'ONLINE',35.6,850,'2026-10-10 07:24:39',1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,'DEV-006','自动组装线B',NULL,'ONLINE',38.2,820,'2026-10-10 07:24:39',2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(7,'DEV-007','质量检测台A',NULL,'ONLINE',30.1,500,'2026-10-10 07:24:39',3,2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(8,'DEV-008','质量检测台B',NULL,'MAINTENANCE',28.5,0,'2026-10-10 07:24:39',4,2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(9,'DEV-009','阳极氧化线',NULL,'ONLINE',32.8,600,'2026-10-10 07:24:39',NULL,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(10,'DEV-010','喷涂工作站',NULL,'ONLINE',40.5,450,'2026-10-10 07:24:39',NULL,2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(11,'DEV-011','激光刻蚀机',NULL,'ALARM',55.2,0,'2026-10-10 07:24:39',NULL,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(12,'DEV-012','包装流水线',NULL,'ONLINE',28.3,300,'2026-10-10 07:24:39',NULL,2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `dash_oee_data` (`id`, `device_id`, `date_hour`, `available_time`, `run_time`, `downtime`, `total_products`, `good_products`, `defective_products`, `ideal_cycle_time`, `oee`, `availability`, `performance`, `quality`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,1,'2026-04-04-08',3600000,3240000,360000,108,106,2,30000,0.8,0.9,0.9,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,1,'2026-04-04-09',3600000,3420000,180000,114,112,2,30000,0.88,0.95,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,1,'2026-04-04-10',3600000,3600000,0,120,118,2,30000,0.98,1,1,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,1,'2026-04-04-14',3600000,3240000,360000,108,106,2,30000,0.8,0.9,0.9,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,1,'2026-04-04-15',3600000,3420000,180000,114,112,2,30000,0.88,0.95,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,1,'2026-04-05-08',3600000,2880000,720000,96,94,2,30000,0.7,0.8,0.8,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(7,1,'2026-04-05-09',3600000,3600000,0,120,118,2,30000,0.98,1,1,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(8,2,'2026-04-04-08',3600000,3420000,180000,95,93,2,35000,0.85,0.95,0.9,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(9,2,'2026-04-04-09',3600000,3240000,360000,90,88,2,35000,0.75,0.9,0.86,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(10,2,'2026-04-04-10',3600000,3600000,0,103,101,2,35000,1,1,1,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(11,2,'2026-04-05-08',3600000,3600000,0,103,101,2,35000,1,1,1,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(12,2,'2026-04-05-09',3600000,3420000,180000,95,93,2,35000,0.85,0.95,0.9,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(13,3,'2026-04-04-08',3600000,3600000,0,80,78,2,45000,1,1,1,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(14,3,'2026-04-04-09',3600000,3240000,360000,72,71,1,45000,0.72,0.9,0.8,0.99,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(15,3,'2026-04-05-08',3600000,2880000,720000,64,63,1,45000,0.64,0.8,0.8,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `dash_production_stats` (`id`, `stat_date`, `workstation_id`, `work_order_id`, `plan_quantity`, `completed_quantity`, `qualified_quantity`, `defective_quantity`, `oee_rate`, `availability_rate`, `performance_rate`, `quality_rate`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'2026-03-30',1,NULL,500,480,470,10,0.85,0.9,0.96,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,'2026-03-31',1,NULL,500,495,485,10,0.88,0.92,0.96,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,'2026-04-01',1,NULL,500,500,492,8,0.9,0.95,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,'2026-04-02',1,NULL,500,420,410,10,0.75,0.8,0.96,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,'2026-04-03',1,NULL,500,490,480,10,0.87,0.92,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,'2026-04-04',1,NULL,500,505,495,10,0.9,0.95,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(7,'2026-04-05',1,NULL,500,350,344,6,0.82,0.88,0.94,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(8,'2026-03-30',2,NULL,400,380,372,8,0.82,0.88,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(9,'2026-03-31',2,NULL,400,395,387,8,0.86,0.91,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(10,'2026-04-01',2,NULL,400,400,392,8,0.88,0.93,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(11,'2026-04-02',2,NULL,400,350,343,7,0.78,0.85,0.94,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(12,'2026-04-03',2,NULL,400,395,387,8,0.86,0.91,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(13,'2026-04-04',2,NULL,400,400,392,8,0.88,0.93,0.95,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(14,'2026-04-05',2,NULL,400,300,294,6,0.75,0.8,0.94,0.98,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `inventory` (`id`, `material_id`, `warehouse`, `batch_no`, `quantity`, `locked_quantity`, `last_transaction_time`, `update_time`) VALUES (1,1,'主仓库','INIT-BATCH',200.00,0.00,NULL,'2026-10-10 07:24:42'),(2,2,'主仓库','INIT-BATCH',150.00,0.00,NULL,'2026-10-10 07:24:42'),(3,3,'主仓库','INIT-BATCH',500.00,0.00,NULL,'2026-10-10 07:24:42'),(4,4,'主仓库','INIT-BATCH',3000.00,0.00,NULL,'2026-10-10 07:24:42'),(5,5,'主仓库','INIT-BATCH',2000.00,0.00,NULL,'2026-10-10 07:24:42'),(6,6,'主仓库','INIT-BATCH',50.00,0.00,NULL,'2026-10-10 07:24:42'),(7,7,'主仓库','INIT-BATCH',30.00,0.00,NULL,'2026-10-10 07:24:42'),(8,8,'主仓库','INIT-BATCH',500.00,0.00,NULL,'2026-10-10 07:24:42'),(9,9,'主仓库','INIT-BATCH',300.00,0.00,NULL,'2026-10-10 07:24:42'),(10,10,'主仓库','INIT-BATCH',15.00,0.00,NULL,'2026-10-10 07:24:42'),(11,11,'主仓库','INIT-BATCH',1000.00,0.00,NULL,'2026-10-10 07:24:42');
INSERT INTO `inventory_transaction` (`id`, `transaction_no`, `material_id`, `transaction_type`, `quantity`, `balance_after`, `batch_no`, `reference_type`, `reference_id`, `remark`, `create_by`, `create_time`) VALUES (1,'TX-20260727-0001',1,'RECEIVE',200.00,200.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(2,'TX-20260727-0002',2,'RECEIVE',150.00,150.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(3,'TX-20260727-0003',3,'RECEIVE',500.00,500.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(4,'TX-20260727-0004',4,'RECEIVE',3000.00,3000.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(5,'TX-20260727-0005',5,'RECEIVE',2000.00,2000.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(6,'TX-20260727-0006',8,'RECEIVE',500.00,500.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(7,'TX-20260727-0007',9,'RECEIVE',300.00,300.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42'),(8,'TX-20260727-0008',10,'RECEIVE',15.00,15.00,NULL,NULL,NULL,'初始入库',NULL,'2026-10-10 07:24:42');
INSERT INTO `material` (`id`, `material_code`, `material_name`, `material_type`, `unit`, `spec`, `default_price`, `min_stock`, `max_stock`, `status`, `description`, `deleted`, `create_time`, `update_time`, `deleted_time`, `deleted_by`) VALUES (1,'RAW-001','铝合金板材 A6061','RAW','张','1200x800x2mm',85.00,50.00,500.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(2,'RAW-002','不锈钢板 SUS304','RAW','张','1000x600x1.5mm',120.00,30.00,300.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(3,'RAW-003','PC塑料颗粒','RAW','kg','透明阻燃级',28.50,100.00,2000.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(4,'RAW-004','铜线缆 0.5mm²','RAW','m','纯铜镀锡',3.20,500.00,10000.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(5,'RAW-005','电子芯片 MCU-001','RAW','个','ARM Cortex-M4',15.00,200.00,5000.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(6,'半成品-001','CNC加工毛坯','SEMI','件','A6061粗加工',45.00,20.00,200.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(7,'半成品-002','喷涂半成品','SEMI','件','表面处理完成',35.00,10.00,100.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(8,'成品-001','智能手机外壳 A款','FINISHED','个','A6061 阳极氧化',180.00,100.00,2000.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(9,'成品-002','智能手机外壳 B款','FINISHED','个','SUS304 PVD镀膜',220.00,80.00,1500.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(10,'辅助-001','切削液','SUPPLY','桶','20L/桶',180.00,5.00,30.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL),(11,'辅助-002','砂纸 800目','SUPPLY','张','800目耐磨',1.50,200.00,5000.00,'ACTIVE',NULL,0,'2026-10-10 07:24:42','2026-10-10 07:24:42',NULL,NULL);
INSERT INTO `mes_production_line` (`id`, `line_code`, `line_name`, `status`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'LINE-001','总装生产线A','NORMAL','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,'LINE-002','总装生产线B','NORMAL','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `mes_shift` (`id`, `shift_code`, `shift_name`, `start_time`, `end_time`, `is_work`, `create_time`, `update_time`) VALUES (1,'DAY','白班','08:00:00','18:00:00',1,'2026-10-10 07:24:40','2026-10-10 07:24:40'),(2,'NIGHT','夜班','20:00:00','06:00:00',1,'2026-10-10 07:24:40','2026-10-10 07:24:40');
INSERT INTO `mes_work_calendar` (`id`, `work_date`, `is_workday`, `remark`, `create_time`) VALUES (1,'2026-10-10',0,NULL,'2026-10-10 07:24:43'),(2,'2026-10-11',0,NULL,'2026-10-10 07:24:43'),(3,'2026-10-12',1,NULL,'2026-10-10 07:24:43'),(4,'2026-10-13',1,NULL,'2026-10-10 07:24:43'),(5,'2026-10-14',1,NULL,'2026-10-10 07:24:43'),(6,'2026-10-15',1,NULL,'2026-10-10 07:24:43'),(7,'2026-10-16',1,NULL,'2026-10-10 07:24:43'),(8,'2026-10-17',0,NULL,'2026-10-10 07:24:43'),(9,'2026-10-18',0,NULL,'2026-10-10 07:24:43'),(10,'2026-10-19',1,NULL,'2026-10-10 07:24:43'),(11,'2026-10-20',1,NULL,'2026-10-10 07:24:43'),(12,'2026-10-21',1,NULL,'2026-10-10 07:24:43'),(13,'2026-10-22',1,NULL,'2026-10-10 07:24:43'),(14,'2026-10-23',1,NULL,'2026-10-10 07:24:43'),(15,'2026-10-24',0,NULL,'2026-10-10 07:24:43'),(16,'2026-10-25',0,NULL,'2026-10-10 07:24:43'),(17,'2026-10-26',1,NULL,'2026-10-10 07:24:43'),(18,'2026-10-27',1,NULL,'2026-10-10 07:24:43'),(19,'2026-10-28',1,NULL,'2026-10-10 07:24:43'),(20,'2026-10-29',1,NULL,'2026-10-10 07:24:43'),(21,'2026-10-30',1,NULL,'2026-10-10 07:24:43'),(22,'2026-10-31',0,NULL,'2026-10-10 07:24:43'),(23,'2026-11-01',0,NULL,'2026-10-10 07:24:43'),(24,'2026-11-02',1,NULL,'2026-10-10 07:24:43'),(25,'2026-11-03',1,NULL,'2026-10-10 07:24:43'),(26,'2026-11-04',1,NULL,'2026-10-10 07:24:43'),(27,'2026-11-05',1,NULL,'2026-10-10 07:24:43'),(28,'2026-11-06',1,NULL,'2026-10-10 07:24:43'),(29,'2026-11-07',0,NULL,'2026-10-10 07:24:43'),(30,'2026-11-08',0,NULL,'2026-10-10 07:24:43'),(31,'2026-11-09',1,NULL,'2026-10-10 07:24:43'),(32,'2026-11-10',1,NULL,'2026-10-10 07:24:43'),(33,'2026-11-11',1,NULL,'2026-10-10 07:24:43'),(34,'2026-11-12',1,NULL,'2026-10-10 07:24:43'),(35,'2026-11-13',1,NULL,'2026-10-10 07:24:43'),(36,'2026-11-14',0,NULL,'2026-10-10 07:24:43'),(37,'2026-11-15',0,NULL,'2026-10-10 07:24:43'),(38,'2026-11-16',1,NULL,'2026-10-10 07:24:43'),(39,'2026-11-17',1,NULL,'2026-10-10 07:24:43'),(40,'2026-11-18',1,NULL,'2026-10-10 07:24:43'),(41,'2026-11-19',1,NULL,'2026-10-10 07:24:43'),(42,'2026-11-20',1,NULL,'2026-10-10 07:24:43'),(43,'2026-11-21',0,NULL,'2026-10-10 07:24:43'),(44,'2026-11-22',0,NULL,'2026-10-10 07:24:43'),(45,'2026-11-23',1,NULL,'2026-10-10 07:24:43'),(46,'2026-11-24',1,NULL,'2026-10-10 07:24:43'),(47,'2026-11-25',1,NULL,'2026-10-10 07:24:43'),(48,'2026-11-26',1,NULL,'2026-10-10 07:24:43'),(49,'2026-11-27',1,NULL,'2026-10-10 07:24:43'),(50,'2026-11-28',0,NULL,'2026-10-10 07:24:43'),(51,'2026-11-29',0,NULL,'2026-10-10 07:24:43'),(52,'2026-11-30',1,NULL,'2026-10-10 07:24:43'),(53,'2026-12-01',1,NULL,'2026-10-10 07:24:43'),(54,'2026-12-02',1,NULL,'2026-10-10 07:24:43'),(55,'2026-12-03',1,NULL,'2026-10-10 07:24:43'),(56,'2026-12-04',1,NULL,'2026-10-10 07:24:43'),(57,'2026-12-05',0,NULL,'2026-10-10 07:24:43'),(58,'2026-12-06',0,NULL,'2026-10-10 07:24:43'),(59,'2026-12-07',1,NULL,'2026-10-10 07:24:43'),(60,'2026-12-08',1,NULL,'2026-10-10 07:24:43');
INSERT INTO `mes_workstation` (`id`, `workstation_code`, `workstation_name`, `production_line_id`, `status`, `capacity_per_hour`, `is_bottleneck`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'WS-001','工位1',1,'IDLE',100,0,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,'WS-002','工位2',1,'IDLE',100,0,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,'WS-003','工位3',2,'IDLE',100,0,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,'WS-004','工位4',2,'IDLE',100,0,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `proc_parameter` (`id`, `template_id`, `param_name`, `param_code`, `param_value`, `min_value`, `max_value`, `unit`, `sort_order`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,1,'主轴转速','spindle_speed','12000',8000,18000,'RPM',1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,1,'进给速度','feed_rate','1500',500,3000,'mm/min',2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,1,'切削深度','cut_depth','0.5',0.1,2,'mm',3,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,1,'冷却液流量','coolant_flow','10',5,20,'L/min',4,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,2,'主轴转速','spindle_speed','10000',6000,15000,'RPM',1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,2,'进给速度','feed_rate','1000',300,2000,'mm/min',2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(7,2,'切削深度','cut_depth','1.0',0.1,3,'mm',3,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(8,3,'组装压力','assembly_pressure','50',10,100,'N',1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(9,3,'扭矩','torque','2.0',0.5,5,'Nm',2,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(10,3,'温度','temperature','25',20,40,'℃',3,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `proc_step` (`id`, `template_id`, `step_no`, `step_name`, `step_desc`, `duration_min`, `sequence`, `create_time`, `update_time`, `deleted`) VALUES (1,1,1,'CNC粗加工','铝合金外壳粗铣加工',180,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(2,1,2,'CNC精加工','精密尺寸精铣加工',240,2,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(3,1,3,'表面处理','喷砂阳极氧化前处理',120,3,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(4,1,4,'成品检验','CNC件尺寸检验',60,4,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(5,2,1,'下料','原材料切割下料',90,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(6,2,2,'CNC加工','标准CNC铣削加工',180,2,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(7,2,3,'去毛刺','去毛刺打磨',60,3,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(8,3,1,'预组装','零件预装配',120,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(9,3,2,'整机装配','整机组装作业',240,2,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(10,3,3,'功能测试','整机功能测试',90,3,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(11,3,4,'包装入库','清洁包装入库',60,4,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(12,4,1,'外观检测','外观缺陷检测',60,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(13,4,2,'功能检测','性能功能测试',120,2,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(14,4,3,'尺寸检测','高精度尺寸测量',90,3,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(15,5,1,'喷装底漆','底漆喷涂',90,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(16,5,2,'喷装面漆','面漆喷涂',120,2,'2026-10-10 07:24:43','2026-10-10 07:24:43',0),(17,5,3,'烘干固化','高温烘干固化',180,3,'2026-10-10 07:24:43','2026-10-10 07:24:43',0);
INSERT INTO `proc_template` (`id`, `template_name`, `template_code`, `product_model`, `status`, `description`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'CNC精密加工工艺','CNC-001','iPhone 16 Pro','PUBLISHED','适用于手机外壳的CNC精密加工工艺，包含粗加工、精加工、抛光等工序','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,'CNC标准工艺','CNC-002','通用','PUBLISHED','标准CNC加工工艺，适用于各类电子产品外壳','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,'组装工艺标准','ASM-001','通用','PUBLISHED','标准组装工艺流程，包含预装、组装、检测、包装工序','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,'检测工艺标准','INS-001','通用','PUBLISHED','质量检测工艺标准，包含外观检测、功能检测、尺寸检测','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,'阳极氧化工艺','ANO-001','iPhone 16 Pro','PUBLISHED','金属外壳阳极氧化处理工艺','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,'喷涂工艺标准','SPR-001','通用','DRAFT','标准喷涂工艺，适用于塑料和金属外壳','2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `qms_quality_record` (`id`, `work_order_id`, `work_order_no`, `sn`, `device_id`, `workstation_id`, `operator_id`, `check_type`, `check_result`, `defect_type`, `defect_desc`, `check_time`, `remark`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,1,NULL,'SN0010010098',NULL,NULL,NULL,'巡检','PASS',NULL,NULL,'2026-04-05 10:30:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,1,NULL,'SN0010010099',NULL,NULL,NULL,'巡检','PASS',NULL,NULL,'2026-04-05 10:35:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,1,NULL,'SN0010010100',NULL,NULL,NULL,'巡检','FAIL','外观缺陷','表面有划痕','2026-04-05 10:40:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,4,NULL,'SN0040010050',NULL,NULL,NULL,'巡检','PASS',NULL,NULL,'2026-04-04 11:00:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,4,NULL,'SN0040010051',NULL,NULL,NULL,'巡检','PASS',NULL,NULL,'2026-04-04 11:05:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,4,NULL,'SN0040010052',NULL,NULL,NULL,'巡检','FAIL','尺寸超差','孔径偏小0.15mm','2026-04-04 11:10:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(7,7,NULL,'SN0070010001',NULL,NULL,NULL,'首检','PASS',NULL,NULL,'2026-04-03 10:30:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(8,7,NULL,'SN0070010002',NULL,NULL,NULL,'巡检','PASS',NULL,NULL,'2026-04-03 11:00:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(9,7,NULL,'SN0070010050',NULL,NULL,NULL,'巡检','PASS',NULL,NULL,'2026-04-04 15:00:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(10,4,NULL,'SN0040010800',NULL,NULL,NULL,'巡检','FAIL','外观缺陷','边缘有微小磕碰','2026-04-05 09:30:00',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);
INSERT INTO `qms_traceability` (`id`, `sn`, `work_order_id`, `process_step`, `material_batch_no`, `equipment_id`, `operator_id`, `param_snapshot`, `quality_result`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'SN00100001',1,'PROC001','BATCH-20260401',1,1,'{\"temp\":75,\"speed\":50}','PASSED','2026-10-10 07:24:41','2026-10-10 07:24:41',0,0,NULL,NULL),(2,'SN00100002',1,'PROC001','BATCH-20260401',1,1,'{\"temp\":76,\"speed\":51}','PASSED','2026-10-10 07:24:41','2026-10-10 07:24:41',0,0,NULL,NULL),(3,'SN00100003',1,'PROC002','BATCH-20260401',1,1,'{\"temp\":92,\"speed\":48}','FAILED','2026-10-10 07:24:41','2026-10-10 07:24:41',0,0,NULL,NULL),(4,'SN00100004',1,'PROC001','BATCH-20260401',1,1,'{\"temp\":74,\"speed\":52}','PASSED','2026-10-10 07:24:41','2026-10-10 07:24:41',0,0,NULL,NULL);
INSERT INTO `sys_permission` (`id`, `permission_name`, `permission_code`, `permission_type`, `parent_id`, `path`, `icon`, `sort`, `status`, `create_time`, `update_time`, `deleted`, `deleted_time`, `deleted_by`, `version`) VALUES (1,'仪表盘','dashboard','MENU',0,'/dashboard',NULL,1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(2,'工单管理','workorder','MENU',0,'/workorder',NULL,2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(3,'工单查看','workorder:view','BUTTON',2,'',NULL,1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(4,'工单创建','workorder:create','BUTTON',2,'',NULL,2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(5,'工单编辑','workorder:edit','BUTTON',2,'',NULL,3,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(6,'工单删除','workorder:delete','BUTTON',2,'',NULL,4,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(7,'工艺管理','process','MENU',0,'/process',NULL,3,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(8,'工艺查看','process:view','BUTTON',3,'',NULL,1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(9,'工艺创建','process:create','BUTTON',3,'',NULL,2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(10,'工艺编辑','process:edit','BUTTON',3,'',NULL,3,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(11,'质量管理','quality','MENU',0,'/quality',NULL,4,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(12,'质量查看','quality:view','BUTTON',4,'',NULL,1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(13,'质量创建','quality:create','BUTTON',4,'',NULL,2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(14,'质量删除','quality:delete','BUTTON',4,'',NULL,3,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(15,'设备监控','device','MENU',0,'/device',NULL,5,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(16,'设备查看','device:view','BUTTON',5,'',NULL,1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(17,'设备控制','device:control','BUTTON',5,'',NULL,2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(18,'生产报表','report','MENU',0,'/report',NULL,6,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(19,'报表查看','report:view','BUTTON',6,'',NULL,1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(20,'报表导出','report:export','BUTTON',6,'',NULL,2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(21,'个人中心','profile','MENU',0,'/profile',NULL,7,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(22,'系统设置','settings','MENU',0,'/settings',NULL,8,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(23,'用户管理','user:manage','MENU',0,'/user',NULL,9,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(24,'角色管理','role:manage','MENU',0,'/role',NULL,10,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(25,'权限管理','permission:manage','MENU',0,'/permission',NULL,11,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(26,'生产调度','planning','MENU',0,'/planning',NULL,2,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0,NULL,NULL,0),(27,'排产查看','planning:view','BUTTON',26,'',NULL,1,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0,NULL,NULL,0),(28,'排产编辑','planning:edit','BUTTON',26,'',NULL,2,1,'2026-10-10 07:24:43','2026-10-10 07:24:43',0,NULL,NULL,0);
INSERT INTO `sys_permission` (`permission_name`, `permission_code`, `permission_type`, `parent_id`, `path`, `sort`, `status`) VALUES
('基础数据查看', 'basic:view', 'BUTTON', 0, '', 12, 1),
('库存查看', 'inventory:view', 'BUTTON', 0, '', 13, 1);

INSERT INTO `sys_role` (`id`, `role_name`, `role_code`, `description`, `sort`, `status`, `create_time`, `update_time`, `deleted`, `deleted_time`, `deleted_by`, `version`) VALUES (1,'超级管理员','ADMIN','拥有系统所有权限',1,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(2,'生产主管','MANAGER','负责生产管理相关权限',2,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(3,'生产员工','USER','基本操作权限',3,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(4,'质检员','QC','质量检验相关权限',4,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0),(5,'设备工程师','ENGINEER','设备维护相关权限',5,1,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,NULL,NULL,0);
INSERT INTO `sys_role_permission` (`id`, `role_id`, `permission_id`, `sort`, `create_time`, `deleted_time`, `deleted_by`, `version`) VALUES (1,1,1,0,'2026-10-10 07:24:39',NULL,NULL,0),(2,1,2,0,'2026-10-10 07:24:39',NULL,NULL,0),(3,1,3,0,'2026-10-10 07:24:39',NULL,NULL,0),(4,1,4,0,'2026-10-10 07:24:39',NULL,NULL,0),(5,1,5,0,'2026-10-10 07:24:39',NULL,NULL,0),(6,1,6,0,'2026-10-10 07:24:39',NULL,NULL,0),(7,1,7,0,'2026-10-10 07:24:39',NULL,NULL,0),(8,1,8,0,'2026-10-10 07:24:39',NULL,NULL,0),(9,1,9,0,'2026-10-10 07:24:39',NULL,NULL,0),(10,1,10,0,'2026-10-10 07:24:39',NULL,NULL,0),(11,1,11,0,'2026-10-10 07:24:39',NULL,NULL,0),(12,1,12,0,'2026-10-10 07:24:39',NULL,NULL,0),(13,1,13,0,'2026-10-10 07:24:39',NULL,NULL,0),(14,1,14,0,'2026-10-10 07:24:39',NULL,NULL,0),(15,1,15,0,'2026-10-10 07:24:39',NULL,NULL,0),(16,1,16,0,'2026-10-10 07:24:39',NULL,NULL,0),(17,1,17,0,'2026-10-10 07:24:39',NULL,NULL,0),(18,1,18,0,'2026-10-10 07:24:39',NULL,NULL,0),(19,1,19,0,'2026-10-10 07:24:39',NULL,NULL,0),(20,1,20,0,'2026-10-10 07:24:39',NULL,NULL,0),(21,1,21,0,'2026-10-10 07:24:39',NULL,NULL,0),(22,1,22,0,'2026-10-10 07:24:39',NULL,NULL,0),(23,1,23,0,'2026-10-10 07:24:39',NULL,NULL,0),(24,1,24,0,'2026-10-10 07:24:39',NULL,NULL,0),(25,1,25,0,'2026-10-10 07:24:39',NULL,NULL,0),(32,2,1,0,'2026-10-10 07:24:39',NULL,NULL,0),(33,2,15,0,'2026-10-10 07:24:39',NULL,NULL,0),(34,2,16,0,'2026-10-10 07:24:39',NULL,NULL,0),(35,2,7,0,'2026-10-10 07:24:39',NULL,NULL,0),(36,2,8,0,'2026-10-10 07:24:39',NULL,NULL,0),(37,2,21,0,'2026-10-10 07:24:39',NULL,NULL,0),(38,2,11,0,'2026-10-10 07:24:39',NULL,NULL,0),(39,2,12,0,'2026-10-10 07:24:39',NULL,NULL,0),(40,2,18,0,'2026-10-10 07:24:39',NULL,NULL,0),(41,2,19,0,'2026-10-10 07:24:39',NULL,NULL,0),(42,2,2,0,'2026-10-10 07:24:39',NULL,NULL,0),(43,2,4,0,'2026-10-10 07:24:39',NULL,NULL,0),(44,2,5,0,'2026-10-10 07:24:39',NULL,NULL,0),(45,2,3,0,'2026-10-10 07:24:39',NULL,NULL,0),(47,3,1,0,'2026-10-10 07:24:39',NULL,NULL,0),(48,3,7,0,'2026-10-10 07:24:39',NULL,NULL,0),(49,3,8,0,'2026-10-10 07:24:39',NULL,NULL,0),(50,3,21,0,'2026-10-10 07:24:39',NULL,NULL,0),(51,3,2,0,'2026-10-10 07:24:39',NULL,NULL,0),(52,3,3,0,'2026-10-10 07:24:39',NULL,NULL,0),(54,4,1,0,'2026-10-10 07:24:39',NULL,NULL,0),(55,4,21,0,'2026-10-10 07:24:39',NULL,NULL,0),(56,4,11,0,'2026-10-10 07:24:39',NULL,NULL,0),(57,4,13,0,'2026-10-10 07:24:39',NULL,NULL,0),(58,4,12,0,'2026-10-10 07:24:39',NULL,NULL,0),(61,5,1,0,'2026-10-10 07:24:39',NULL,NULL,0),(62,5,15,0,'2026-10-10 07:24:39',NULL,NULL,0),(63,5,17,0,'2026-10-10 07:24:39',NULL,NULL,0),(64,5,16,0,'2026-10-10 07:24:39',NULL,NULL,0),(65,5,21,0,'2026-10-10 07:24:39',NULL,NULL,0),(68,1,26,0,'2026-10-10 07:24:43',NULL,NULL,0),(69,1,28,0,'2026-10-10 07:24:43',NULL,NULL,0),(70,1,27,0,'2026-10-10 07:24:43',NULL,NULL,0),(71,2,26,0,'2026-10-10 07:24:43',NULL,NULL,0),(72,2,28,0,'2026-10-10 07:24:43',NULL,NULL,0),(73,2,27,0,'2026-10-10 07:24:43',NULL,NULL,0),(74,3,26,0,'2026-10-10 07:24:43',NULL,NULL,0),(75,3,27,0,'2026-10-10 07:24:43',NULL,NULL,0);
-- V21 read permissions for built-in roles
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id FROM `sys_role` r JOIN `sys_permission` p ON p.permission_code IN ('basic:view', 'inventory:view')
WHERE r.role_code = 'ADMIN' AND r.deleted = 0;

INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id FROM `sys_role` r JOIN `sys_permission` p ON p.permission_code IN ('basic:view', 'inventory:view')
WHERE r.role_code = 'MANAGER' AND r.deleted = 0;

INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id FROM `sys_role` r JOIN `sys_permission` p ON p.permission_code = 'basic:view'
WHERE r.role_code IN ('USER', 'QC') AND r.deleted = 0;

INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id FROM `sys_role` r JOIN `sys_permission` p ON p.permission_code IN ('basic:view', 'inventory:view')
WHERE r.role_code = 'ENGINEER' AND r.deleted = 0;

INSERT INTO `sys_user` (`id`, `username`, `password`, `real_name`, `nickname`, `phone`, `email`, `avatar`, `employee_no`, `department`, `position`, `manager_id`, `hire_date`, `status`, `role`, `role_id`, `create_time`, `update_time`, `deleted`, `deleted_time`, `deleted_by`, `version`) VALUES (1,'admin','$2a$10$zvg7VZPssyWDl.OQ81XXy.hxth3VCA9GIiQXyxzCr2paPSfHQIemO','张伟','管理员','13800138000','admin@mes.com',NULL,'EMP-001','信息技术部','系统管理员',NULL,'2025-01-15',1,'ADMIN',1,'2026-10-10 07:24:38','2026-10-10 07:24:38',0,NULL,NULL,0),(2,'zhangsan','$2a$10$zvg7VZPssyWDl.OQ81XXy.hxth3VCA9GIiQXyxzCr2paPSfHQIemO','张三','张三','13800138001','zhangsan@mes.com',NULL,'EMP-002','生产部','生产主管',1,'2025-03-20',1,'MANAGER',2,'2026-10-10 07:24:38','2026-10-10 07:24:38',0,NULL,NULL,0),(3,'lisi','$2a$10$zvg7VZPssyWDl.OQ81XXy.hxth3VCA9GIiQXyxzCr2paPSfHQIemO','李四','李四','13800138002','lisi@mes.com',NULL,'EMP-003','生产部','生产员工',2,'2025-06-10',1,'USER',3,'2026-10-10 07:24:38','2026-10-10 07:24:38',0,NULL,NULL,0),(4,'wangwu','$2a$10$zvg7VZPssyWDl.OQ81XXy.hxth3VCA9GIiQXyxzCr2paPSfHQIemO','王五','王五','13800138003','wangwu@mes.com',NULL,'EMP-004','质量管理部','质检员',2,'2025-07-01',1,'USER',4,'2026-10-10 07:24:38','2026-10-10 07:24:38',0,NULL,NULL,0),(5,'zhaoliu','$2a$10$zvg7VZPssyWDl.OQ81XXy.hxth3VCA9GIiQXyxzCr2paPSfHQIemO','赵六','赵六','13800138004','zhaoliu@mes.com',NULL,'EMP-005','设备动力部','设备工程师',2,'2025-04-15',1,'USER',5,'2026-10-10 07:24:38','2026-10-10 07:24:38',0,NULL,NULL,0);
INSERT INTO `wo_work_order` (`id`, `order_no`, `product_name`, `product_model`, `plan_quantity`, `completed_quantity`, `status`, `workstation_id`, `process_template_id`, `priority`, `sort_order`, `planned_start_time`, `planned_end_time`, `actual_start_time`, `actual_end_time`, `remark`, `create_by`, `issue_by`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,'WO-20260405001','智能手机外壳','iPhone 16 Pro',1000,350,'IN_PRODUCTION',1,1,'HIGH',999,'2026-08-13 08:00:00','2026-08-13 18:00:00','2026-04-05 09:00:00',NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:55',0,0,NULL,NULL),(2,'WO-20260405002','智能手表表壳','Apple Watch S10',500,0,'ISSUED',2,2,'MEDIUM',999,'2026-08-13 20:00:00','2026-08-14 06:00:00',NULL,NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:55',0,0,NULL,NULL),(3,'WO-20260405003','平板电脑外壳','iPad Pro 13',300,300,'COMPLETED',3,3,'LOW',999,'2026-08-11 08:00:00','2026-08-11 18:00:00','2026-04-01 09:00:00',NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:55',0,0,NULL,NULL),(4,'WO-20260405004','蓝牙耳机外壳','AirPods Pro 3',2000,800,'IN_PRODUCTION',4,4,'HIGH',1,'2026-08-12 20:00:00','2026-08-13 06:00:00','2026-04-04 09:30:00',NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:43',0,0,NULL,NULL),(5,'WO-20260405005','笔记本电脑外壳','MacBook Pro 16',200,0,'CREATED',NULL,3,'MEDIUM',0,'2026-08-18 08:00:00','2026-08-18 18:00:00',NULL,NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:43',0,0,NULL,NULL),(6,'WO-20260405006','智能音箱外壳','HomePod mini',1500,1500,'COMPLETED',1,1,'LOW',1,'2026-08-10 20:00:00','2026-08-11 06:00:00','2026-03-28 09:00:00',NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:43',0,0,NULL,NULL),(7,'WO-20260405007','无线充电器','MagSafe Charger',3000,1200,'IN_PRODUCTION',2,5,'HIGH',1,'2026-08-12 08:00:00','2026-08-12 18:00:00','2026-04-03 08:30:00',NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:43',0,0,NULL,NULL),(8,'WO-20260405008','VR头盔外壳','Vision Pro 2',100,0,'PENDING_QC',3,4,'HIGH',2,'2026-08-11 20:00:00','2026-08-12 06:00:00','2026-04-02 09:00:00',NULL,NULL,NULL,NULL,'2026-10-10 07:24:39','2026-10-10 07:24:43',0,0,NULL,NULL);
INSERT INTO `wo_work_report` (`id`, `work_order_id`, `device_id`, `operator_id`, `report_quantity`, `qualified_quantity`, `defective_quantity`, `report_time`, `sn_start`, `sn_end`, `remark`, `create_time`, `update_time`, `deleted`, `version`, `deleted_time`, `deleted_by`) VALUES (1,1,1,1,100,98,2,'2026-04-05 10:00:00','SN0010010001','SN0010010100',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(2,1,1,1,100,97,3,'2026-04-05 12:00:00','SN0010010101','SN0010010200',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(3,1,1,1,100,99,1,'2026-04-05 14:00:00','SN0010010201','SN0010010300',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(4,1,1,1,50,50,0,'2026-04-05 16:00:00','SN0010010301','SN0010010350',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(5,4,3,1,200,195,5,'2026-04-04 10:00:00','SN0040010001','SN0040010200',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(6,4,3,1,200,198,2,'2026-04-04 14:00:00','SN0040010201','SN0040010400',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(7,4,3,1,200,197,3,'2026-04-04 16:00:00','SN0040010401','SN0040010600',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(8,4,4,1,200,199,1,'2026-04-05 09:00:00','SN0040010601','SN0040010800',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(9,7,2,1,300,295,5,'2026-04-03 10:00:00','SN0070010001','SN0070010300',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(10,7,2,1,300,298,2,'2026-04-03 14:00:00','SN0070010301','SN0070010600',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(11,7,2,1,300,296,4,'2026-04-04 10:00:00','SN0070010601','SN0070010900',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL),(12,7,2,1,300,299,1,'2026-04-04 14:00:00','SN0070010901','SN0070011200',NULL,'2026-10-10 07:24:39','2026-10-10 07:24:39',0,0,NULL,NULL);

SET FOREIGN_KEY_CHECKS = 1;

-- Keep permission tables' AUTO_INCREMENT aligned with the V21 upgrade path
ALTER TABLE `sys_permission` AUTO_INCREMENT = 100000;
ALTER TABLE `sys_role_permission` AUTO_INCREMENT = 100000;
