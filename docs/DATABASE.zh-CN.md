[English](DATABASE.md) | **简体中文**

# Virtual Path MES 数据库设计文档

## 数据库概览

- **数据库名**: mes_db
- **字符集**: utf8mb4
- **存储引擎**: InnoDB

---

## 表结构总览

### 1. 用户表 sys_user

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| username | varchar(50) | 用户名 | NOT NULL, UNIQUE |
| password | varchar(255) | 密码 | NOT NULL |
| real_name | varchar(50) | 真实姓名 | |
| nickname | varchar(50) | 昵称 | |
| phone | varchar(20) | 手机号 | |
| email | varchar(100) | 邮箱 | |
| avatar | varchar(255) | 头像URL | |
| settings | text | 个人设置 JSON（外观 / 语言 / 通知 / 数据偏好） | |
| employee_no | varchar(50) | 员工编号 | UNIQUE |
| department | varchar(50) | 部门 | |
| position | varchar(50) | 岗位 | |
| manager_id | bigint | 直接上级ID | |
| hire_date | date | 入职日期 | |
| status | int | 状态: 1在职 0离职 | DEFAULT 1 |
| role | varchar(20) | 角色字符串 | DEFAULT 'USER' |
| role_id | bigint | 角色ID(关联sys_role) | INDEX |
| token_version | int | Token 版本号：改密/重置密码/角色或状态变更时递增，使旧 Token 全部失效 | NOT NULL, DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

**索引**: `uk_username` (username, deleted), `uk_employee_no` (employee_no), `idx_role_id` (role_id)

> **密码存储规范**: `password` 字段统一存储 BCrypt hash（`$2a$10$` 前缀，Spring Security `BCryptPasswordEncoder` 格式），禁止明文落库。种子数据（admin 等 5 用户，密码均为 `admin123`）的 hash 为真实可校验值。登录/注册/改密一律 BCrypt 加密（登录已移除明文兜底分支）。

---

### 2. 角色表 sys_role

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| role_name | varchar(50) | 角色名称 | NOT NULL |
| role_code | varchar(50) | 角色编码 | NOT NULL, UNIQUE |
| description | varchar(255) | 角色描述 | |
| sort | int | 排序 | DEFAULT 0 |
| status | int | 状态: 1启用 0禁用 | DEFAULT 1 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

---

### 3. 权限表 sys_permission

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| permission_name | varchar(100) | 权限名称 | NOT NULL |
| permission_code | varchar(100) | 权限编码 | NOT NULL, UNIQUE |
| permission_type | varchar(20) | 类型: MENU/BUTTON/API | NOT NULL |
| parent_id | bigint | 父权限ID | DEFAULT 0 |
| path | varchar(255) | 路由路径 | |
| icon | varchar(50) | 图标 | |
| sort | int | 排序 | DEFAULT 0 |
| status | int | 状态: 1启用 0禁用 | DEFAULT 1 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

> **V21 读权限**：`basic:view` 保护生产线 / 工位 / 物料 / BOM / 班次与日历读接口，`inventory:view` 保护库存读接口；内置角色默认分配为 ADMIN（全部）、MANAGER（两项）、ENGINEER（两项）、USER（`basic:view`）、QC（`basic:view`）。

---

### 4. 菜单表 sys_menu

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| menu_name | varchar(50) | 菜单名称 | NOT NULL |
| menu_code | varchar(50) | 菜单编码 | NOT NULL, UNIQUE |
| parent_id | bigint | 父菜单ID | DEFAULT 0 |
| path | varchar(255) | 路由路径 | |
| component | varchar(255) | 组件路径 | |
| icon | varchar(50) | 图标 | |
| sort | int | 排序 | DEFAULT 0 |
| visible | int | 是否可见: 1是 0否 | DEFAULT 1 |
| status | int | 状态: 1启用 0禁用 | DEFAULT 1 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

---

### 5. 角色-权限关联表 sys_role_permission

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| role_id | bigint | 角色ID | NOT NULL, INDEX |
| permission_id | bigint | 权限ID | NOT NULL, INDEX |
| sort | int | 排序 | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

---

### 6. 工单表 wo_work_order

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| order_no | varchar(50) | 工单编号 | NOT NULL, UNIQUE |
| product_name | varchar(100) | 产品名称 | NOT NULL |
| product_model | varchar(100) | 产品型号 | |
| plan_quantity | int | 计划数量 | NOT NULL |
| completed_quantity | int | 已完成数量 | DEFAULT 0 |
| status | varchar(20) | 状态 | NOT NULL |
| workstation_id | bigint | 工位ID | |
| process_template_id | bigint | 工艺模板ID | |
| product_id | bigint | 关联产品物料ID（引用 `material.id`） | |
| bom_id | bigint | 关联 BOM ID（引用 `bom.id`），物料需求按该 BOM 计算 | |
| finished_stock_posted | tinyint | 完工成品是否已入库: 1是 0否 | NOT NULL, DEFAULT 0 |
| priority | varchar(20) | 优先级 | DEFAULT 'MEDIUM' |
| sort_order | int | 同设备内排产顺序（0 表示未排产） | NOT NULL, DEFAULT 0 |
| planned_start_time | datetime | 计划开始时间 | |
| planned_end_time | datetime | 计划结束时间 | |
| actual_start_time | datetime | 实际开始时间 | |
| actual_end_time | datetime | 实际结束时间 | |
| remark | varchar(500) | 备注 | |
| create_by | bigint | 创建人ID | |
| issue_by | bigint | 下发人ID | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

**状态枚举**: CREATED / ISSUED / IN_PRODUCTION / PENDING_QC / COMPLETED / CLOSED

**索引**: `uk_order_no` (order_no, deleted)、`idx_status` (status)、`idx_create_time` (create_time)、`idx_wo_product_id` (product_id，V20 新增)、`idx_wo_bom_id` (bom_id，V20 新增)

---

### 7. 报工记录表 wo_work_report

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | 工单ID | NOT NULL |
| device_id | bigint | 设备ID | |
| operator_id | bigint | 操作员ID | |
| report_quantity | int | 报工数量 | NOT NULL |
| qualified_quantity | int | 合格数量 | |
| defective_quantity | int | 不合格数量 | DEFAULT 0 |
| report_time | datetime | 报工时间 | NOT NULL |
| sn_start | varchar(100) | 序列号起始 | |
| sn_end | varchar(100) | 序列号结束 | |
| remark | varchar(500) | 备注 | |
| audit_status | varchar(20) | 审核状态: PENDING / APPROVED / REJECTED | NOT NULL, DEFAULT 'APPROVED' |
| audit_remark | varchar(500) | 审核意见 | |
| audit_by | bigint | 审核人ID | |
| audit_time | datetime | 审核时间 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

**索引**:
- `idx_work_order_id` (work_order_id)
- `idx_report_time` (report_time)
- `uk_work_report` (work_order_id, report_time, deleted) — V5.5 复合唯一索引

---

### 8. 工艺模板表 proc_template

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| template_name | varchar(100) | 模板名称 | NOT NULL |
| template_code | varchar(50) | 模板编码 | NOT NULL, UNIQUE (template_code, deleted) |
| product_model | varchar(100) | 适用产品型号 | |
| status | varchar(20) | 状态 | DEFAULT 'DRAFT' |
| description | varchar(500) | 描述 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| version | int | 乐观锁 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |

**状态枚举**: DRAFT / PUBLISHED

---

### 9. 工艺参数表 proc_parameter

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| template_id | bigint | 模板ID | NOT NULL |
| param_name | varchar(100) | 参数名称 | NOT NULL |
| param_code | varchar(50) | 参数编码 | NOT NULL |
| param_value | varchar(100) | 参数值（默认值） | |
| unit | varchar(20) | 单位 | |
| min_value | double | 最小值 | |
| max_value | double | 最大值 | |
| sort_order | int | 排序 | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| version | int | 乐观锁 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |

**索引**:
- `idx_template_id` (template_id)
- `uk_template_parameter` (template_id, param_name, deleted) — V5.5 复合唯一索引

---

### 10. 工艺工序步骤表 proc_step

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| template_id | bigint | 模板ID | NOT NULL |
| step_no | int | 工序序号 | NOT NULL, DEFAULT 1 |
| step_name | varchar(100) | 工序名称 | NOT NULL |
| step_desc | varchar(500) | 工序描述 | |
| duration_min | int | 标准工时(分钟) | |
| sequence | int | 执行顺序 | NOT NULL, DEFAULT 1 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |

**索引**:
- `idx_template_id` (template_id)

**说明**: 工艺模板的工序步骤清单，按 `sequence` 升序排列；模板复制（`POST /process/template/{id}/copy`）时级联复制；仅 DRAFT 状态模板可增删改（`assertTemplateEditable` 拦截）

---

### 11. 生产线表 mes_production_line

生产线主数据；工位与设备状态记录关联生产线。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| line_code | varchar(50) | 生产线编码 | NOT NULL |
| line_name | varchar(100) | 生产线名称 | NOT NULL |
| status | varchar(20) | 状态: NORMAL/STOPPED | DEFAULT 'NORMAL' |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`uk_line_code` (line_code)

---

### 12. 工位表 mes_workstation

工位主数据，含 APS 排产使用的每小时产能与瓶颈标记（字段由 V11 新增）。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| workstation_code | varchar(50) | 工位编码 | NOT NULL |
| workstation_name | varchar(100) | 工位名称 | NOT NULL |
| production_line_id | bigint | 生产线ID |  |
| status | varchar(20) | 状态: IDLE/RUNNING/STOPPED | DEFAULT 'IDLE' |
| capacity_per_hour | int | 每小时产能(件) | NOT NULL, DEFAULT 100 |
| is_bottleneck | tinyint | 是否瓶颈设备（1 是） | NOT NULL, DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`uk_workstation_code` (workstation_code)

---

### 13. 排产班次表 mes_shift

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| shift_code | varchar(20) | 班次编码: DAY/NIGHT | NOT NULL, UNIQUE |
| shift_name | varchar(50) | 班次名称 | NOT NULL |
| start_time | time | 开始时间 | NOT NULL |
| end_time | time | 结束时间 | NOT NULL |
| is_work | tinyint | 是否排产可用: 1是 0否 | DEFAULT 1 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**种子数据**: DAY 白班 08:00-18:00 / NIGHT 夜班 20:00-06:00（跨天班次，排产自动处理跨零点）

---

### 14. 排产工作日历表 mes_work_calendar

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| work_date | date | 日期 | NOT NULL, UNIQUE |
| is_workday | tinyint | 是否工作日: 1是 0否 | DEFAULT 1 |
| remark | varchar(200) | 备注(如节假日) | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |

**说明**: 自动排程与冲突检测的工作日约束；V11 初始化当前起 60 个自然日（周末为非工作日）

---

### 15. 排产明细表 wo_schedule（工序级）

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID（雪花） | PK |
| work_order_id | bigint | 工单ID | NOT NULL, INDEX |
| step_id | bigint | 工序ID(proc_step) | |
| step_no | int | 工序序号 | NOT NULL, DEFAULT 1 |
| step_name | varchar(100) | 工序名称 | |
| workstation_id | bigint | 设备ID | NOT NULL, INDEX |
| duration_min | int | 计划工时(分钟) | NOT NULL, DEFAULT 60 |
| planned_start | datetime | 计划开始 | NOT NULL, INDEX |
| planned_end | datetime | 计划结束 | NOT NULL, INDEX |
| sort_order | int | 同设备内顺序 | DEFAULT 0 |
| status | varchar(20) | 排产状态: PLANNED/FROZEN/RELEASED/HOLD | NOT NULL, DEFAULT 'PLANNED' |
| bottleneck | tinyint | 是否瓶颈工序 | DEFAULT 0 |
| operator_id | bigint | 排产人 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |

**索引**: `idx_work_order` (work_order_id), `idx_workstation` (workstation_id), `idx_plan_time` (planned_start, planned_end)

**状态枚举**: PLANNED 已排产 / FROZEN 已冻结 / RELEASED 已下发 / HOLD 挂起

**说明**: 排产看板的核心表，一工单按工艺模板拆分为多行（每道工序一行）；冻结/下发工序禁止拖拽调整；`move` 支持单工序/整单移动与跨设备切换

---

### 16. 排产变更日志表 wo_schedule_log

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | 工单ID | INDEX |
| schedule_id | bigint | 排产明细ID | |
| action | varchar(30) | 操作: AUTO_PLAN/REPLAN/MOVE/SWAP/RESIZE/FREEZE/UNFREEZE/RELEASE/HOLD/UNDO/ASSIGN/UNASSIGN | NOT NULL |
| action_desc | varchar(500) | 操作描述 | |
| before_json | text | 操作前快照 | |
| after_json | text | 操作后快照 | |
| operator_id | bigint | 操作人 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |

**索引**: `idx_work_order` (work_order_id), `idx_create_time` (create_time)

**说明**: 看板「变更日志」页签数据源，记录排产全操作审计；时间使用应用本地时间（避免 MySQL UTC 时区 8 小时偏差）

---

### 17. 物料主数据表 material

物料主数据，供 BOM、库存与生产使用。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| material_code | varchar(50) | 物料编码 | NOT NULL |
| material_name | varchar(200) | 物料名称 | NOT NULL |
| material_type | varchar(50) | 物料类型: RAW/SEMI/FINISHED/SUPPLY（旧中文值迁移为这些编码） | NOT NULL |
| unit | varchar(20) | 单位（默认 个） | NOT NULL, DEFAULT '个' |
| spec | varchar(200) | 规格型号 |  |
| default_price | decimal(12,2) | 默认单价 | DEFAULT 0.00 |
| min_stock | decimal(12,2) | 最低库存 | DEFAULT 0.00 |
| max_stock | decimal(12,2) | 最高库存 | DEFAULT 0.00 |
| status | varchar(20) | 状态: ACTIVE/INACTIVE | NOT NULL, DEFAULT 'ACTIVE' |
| description | text | 物料描述 |  |
| deleted | tinyint | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`uk_material_code` (material_code, deleted)

---

### 18. BOM 物料清单表 bom

BOM 主表；明细行存储在 `bom_item`。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| bom_code | varchar(50) | BOM编号 | NOT NULL |
| bom_name | varchar(200) | BOM名称 | NOT NULL |
| product_id | bigint | 成品物料ID | NOT NULL |
| product_quantity | decimal(12,2) | 成品数量 | NOT NULL, DEFAULT 1.00 |
| version | varchar(20) | 版本 | NOT NULL, DEFAULT 'V1.0' |
| status | varchar(20) | 状态: DRAFT/VALIDATED/PUBLISHED/RELEASED | NOT NULL, DEFAULT 'DRAFT' |
| description | text | BOM描述 |  |
| deleted | tinyint | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| create_by | bigint | 创建人ID |  |
| update_by | bigint | 更新人ID |  |

**索引**：`uk_bom_code` (bom_code, deleted)

---

### 19. BOM 明细表 bom_item

BOM 明细行，关联物料主数据。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| bom_id | bigint | BOM 主表ID | NOT NULL |
| material_id | bigint | 物料ID | NOT NULL |
| quantity | decimal(12,4) | 用量 | NOT NULL |
| unit | varchar(20) | 单位 |  |
| scrap_rate | decimal(5,2) | 损耗率(%) | DEFAULT 0.00 |
| sequence | int | 工序顺序 | DEFAULT 0 |
| remark | varchar(500) | 备注 |  |
| deleted | tinyint | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间（V19 为兼容 `BaseEntity` 新增） | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |

**索引**：`idx_bom_id` (bom_id), `idx_material_id` (material_id)

---

### 20. 库存表 inventory

按物料 / 仓库 / 批次记录当前库存；`available_quantity` 为数据库生成列。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| material_id | bigint | 物料ID | NOT NULL |
| warehouse | varchar(50) | 仓库（默认主仓库） | DEFAULT '主仓库' |
| batch_no | varchar(100) | 批次号 |  |
| quantity | decimal(12,2) | 当前数量 | NOT NULL, DEFAULT 0.00 |
| locked_quantity | decimal(12,2) | 锁定数量 | NOT NULL, DEFAULT 0.00 |
| available_quantity | decimal(12,2) | 可用数量（生成列 = quantity - locked_quantity，只读） | GENERATED ALWAYS AS (quantity - locked_quantity) STORED |
| last_transaction_time | datetime | 最后交易时间 |  |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |

**索引**：`uk_material_warehouse` (material_id, warehouse, batch_no)

---

### 21. 库存交易记录表 inventory_transaction

库存交易流水，记录入库、出库与调整以便追溯。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| transaction_no | varchar(50) | 交易编号 | NOT NULL |
| material_id | bigint | 物料ID | NOT NULL |
| transaction_type | varchar(30) | 类型: RECEIVE/ISSUE/TRANSFER/ADJUST/RETURN | NOT NULL |
| quantity | decimal(12,2) | 数量（正数入库，负数出库） | NOT NULL |
| balance_after | decimal(12,2) | 交易后结存 | NOT NULL |
| batch_no | varchar(100) | 批次号 |  |
| reference_type | varchar(50) | 关联类型: WORK_ORDER/BOM/QC/ADJUST（库存调整使用 `ADJUST`） |  |
| reference_id | bigint | 关联ID |  |
| remark | varchar(500) | 备注 |  |
| create_by | bigint | 创建人ID |  |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |

**索引**：`idx_batch_no` (batch_no), `idx_material_id` (material_id), `idx_transaction_no` (transaction_no)

---

### 22. 质检记录表 qms_quality_record

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | 工单ID | |
| work_order_no | varchar(50) | 工单号 | |
| sn | varchar(100) | 产品序列号SN | |
| device_id | bigint | 设备ID | |
| workstation_id | bigint | 工位ID | |
| operator_id | bigint | 操作员ID | |
| check_type | varchar(20) | 检验类型: IPQC/FQC/OQC（兼容中文 巡检/首检/终检） | |
| check_result | varchar(20) | 检验结果: PENDING/PASSED/FAILED/REWORK（兼容 PASS/FAIL） | |
| defect_type | varchar(50) | 缺陷类型 | |
| defect_desc | varchar(500) | 缺陷描述 | |
| check_time | datetime | 检验时间 | |
| remark | varchar(500) | 备注 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |
| version | int | 乐观锁 | DEFAULT 0 |

**检验类型**: IPQC / FQC / OQC（兼容中文 巡检 / 首检 / 终检）
**检验结果**: PENDING / PASSED / FAILED / REWORK（兼容 PASS / FAIL）

**索引**:
- `idx_work_order_id` (work_order_id)
- `idx_sn` (sn)
- `idx_check_time` (check_time)

---

### 23. 追溯记录表 qms_traceability

按产品 SN 与工序步骤记录追溯快照；支持按 SN 正向追溯与按工单反向追溯。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| sn | varchar(100) | 产品序列号 SN | NOT NULL |
| work_order_id | bigint | 工单ID | NOT NULL |
| process_step | varchar(50) | 工序步骤 |  |
| material_batch_no | varchar(50) | 物料批次号 |  |
| equipment_id | bigint | 设备ID |  |
| operator_id | bigint | 操作员ID |  |
| param_snapshot | text | 过程参数快照（JSON） |  |
| quality_result | varchar(20) | 质量结果 |  |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`idx_sn` (sn), `idx_work_order_id` (work_order_id)

---

### 24. 设备状态表 dash_device_status

设备主数据与实时状态；由看板模拟接口及 Kafka 设备数据消费更新。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| device_code | varchar(50) | 设备编码 | NOT NULL |
| device_name | varchar(100) | 设备名称 |  |
| device_type | varchar(50) | 设备类型 |  |
| protocol | varchar(32) | 接入协议: MQTT / MODBUS_TCP / OPC_UA / SECS_GEM / HTTP / 自定义 |  |
| status | varchar(20) | 状态: ONLINE/OFFLINE/MAINTENANCE/ALARM |  |
| temperature | double | 温度 |  |
| speed | double | 速度 |  |
| last_heartbeat | datetime | 最后心跳时间 |  |
| workstation_id | bigint | 工位ID |  |
| production_line_id | bigint | 生产线ID |  |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`idx_status` (status), `uk_device_code` (device_code, deleted)

---

### 25. 告警事件表 dash_alarm_event

设备告警事件记录，由 .NET 网关状态变更消息经 Kafka `mes-alarm-event` 消费写入（`KafkaAlarmEventConsumer`），也可通过 `/alarm` REST API 手动创建。

| 字段 | 类型 | 说明 | 约束 |
|------|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| alarm_code | varchar(64) | 告警编码 | |
| message | text | 告警消息 | |
| level | varchar(32) | 级别: CRITICAL/WARNING/INFO | DEFAULT 'WARNING' |
| alarm_type | varchar(64) | 告警类型 | |
| device_code | varchar(64) | 设备编码 | INDEX |
| device_name | varchar(128) | 设备名称 | |
| status | varchar(32) | 状态: ACTIVE/ACKNOWLEDGED/RESOLVED | DEFAULT 'ACTIVE' |
| occurrence_time | datetime | 发生时间 | INDEX |
| ack_time | datetime | 确认时间 | |
| ack_user | varchar(64) | 确认人 | |
| resolve_time | datetime | 解决时间 | |
| resolve_user | varchar(64) | 解决人 | |
| remarks | text | 备注 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人ID | |

**数据链路**: MQTT `mes/device/{id}/status` → .NET 网关 → Kafka `mes-alarm-event` → `KafkaAlarmEventConsumer` → 本表 + 同步 `dash_device_status.status`

---

### 26. 生产统计表 dash_production_stats

按日期、工位与工单汇总的生产统计。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| stat_date | varchar(10) | 统计日期（yyyy-MM-dd） | NOT NULL |
| workstation_id | bigint | 工位ID |  |
| work_order_id | bigint | 工单ID |  |
| plan_quantity | int | 计划数量 | DEFAULT 0 |
| completed_quantity | int | 完成数量 | DEFAULT 0 |
| qualified_quantity | int | 合格数量 | DEFAULT 0 |
| defective_quantity | int | 不合格数量 | DEFAULT 0 |
| oee_rate | double | OEE |  |
| availability_rate | double | 可用率 |  |
| performance_rate | double | 性能率 |  |
| quality_rate | double | 质量率 |  |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`idx_stat_date` (stat_date)

---

### 27. OEE 数据表 dash_oee_data

按设备与小时统计的 OEE 及可用率 / 性能率 / 质量率指标。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| device_id | bigint | 设备ID |  |
| date_hour | varchar(13) | 小时（yyyy-MM-dd-HH） | NOT NULL |
| available_time | bigint | 可用时间（毫秒） | DEFAULT 0 |
| run_time | bigint | 运行时间（毫秒） | DEFAULT 0 |
| downtime | bigint | 停机时间（毫秒） | DEFAULT 0 |
| total_products | int | 总产量 | DEFAULT 0 |
| good_products | int | 良品数 | DEFAULT 0 |
| defective_products | int | 不良数 | DEFAULT 0 |
| ideal_cycle_time | double | 理想周期时间 |  |
| oee | double | OEE |  |
| availability | double | 可用率 |  |
| performance | double | 性能率 |  |
| quality | double | 质量率 |  |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除（0 未删除，1 已删除） | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 |  |
| deleted_by | bigint | 删除人ID |  |

**索引**：`idx_device_date_hour` (device_id, date_hour)

---

### 28. AI 对话记录表 ai_chat_conversations

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | varchar(36) | 对话ID (UUID) | PK |
| user_id | varchar(50) | 用户ID | NOT NULL, INDEX |
| title | varchar(200) | 对话标题 | DEFAULT '新对话' |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除 | DEFAULT 0 |

**索引**: `idx_user_id` (user_id), `idx_update_time` (update_time)

---

### 29. AI 消息记录表 ai_chat_messages

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| conversation_id | varchar(36) | 所属对话ID | NOT NULL, INDEX |
| role | varchar(20) | 角色: user / assistant | NOT NULL |
| content | text | 消息内容 (Markdown) | NOT NULL |
| steps | json | Agent 执行步骤 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |

**索引**: `idx_conversation_id` (conversation_id)

---

### 30. AI 分析历史表 ai_analysis_history

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| user_id | varchar(50) | 用户ID | NOT NULL, DEFAULT 'default', INDEX |
| device_code | varchar(50) | 设备编码 | |
| device_name | varchar(100) | 设备名称 | |
| analysis_type | varchar(20) | 分析类型: spc / energy / capacity / llm | NOT NULL, INDEX |
| result_data | json | 分析结果数据 (完整JSON) | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |

**索引**: `idx_user_id` (user_id), `idx_type` (analysis_type)

**说明**:
- 由 mes-ai-service 独有（与 ai_chat_* 表同属 AI 服务域）
- 按 `user_id` 隔离，按 `device_code` 过滤（每台设备只看自己的历史）
- `DELETE /api/v1/agent/analysis/{id}` 物理删除（校验 user_id）

---

### 31. 数据库迁移标记表 schema_migration_marker

`V10_1` 使用的一次性迁移标记表，每次只应执行一次的迁移完成后写入标记。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| migration | varchar(100) | 迁移标识（如 `V10_1`） | PK |
| applied_at | datetime | 执行时间 | DEFAULT CURRENT_TIMESTAMP |

**说明**：升级路径由 `V10_1` / `V19` 创建；`sql/init.sql` 也包含该表并预置 `V10_1` / `V20` / `V21` / `V22` / `V23` / `V24` / `V25` / `V26` / `V27` / `V28` / `V29` 记录，使全新安装与旧库升级最终都包含相同的 45 张表。

---

### 32. 工单物料领用汇总表 wo_material_issue

按工单 + 物料记录累计领料 / 退料数量，由 `V20__work_order_material.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | 工单ID | NOT NULL |
| material_id | bigint | 物料ID | NOT NULL |
| required_quantity | decimal(14,4) | BOM 需求数量（含损耗率） | NOT NULL, DEFAULT 0.0000 |
| issued_quantity | decimal(14,4) | 累计领料数量 | NOT NULL, DEFAULT 0.0000 |
| returned_quantity | decimal(14,4) | 累计退料数量 | NOT NULL, DEFAULT 0.0000 |
| unit | varchar(20) | 单位 | DEFAULT '' |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `uk_wo_material` (work_order_id, material_id)、`idx_wo_material_material` (material_id)

**说明**:
- 净领料数量 = `issued_quantity - returned_quantity`；剩余需求 = `max(required_quantity - 净领料, 0)`
- 领料时按可用库存扣减（保留锁定库存），写入 `ISSUE` 流水，`reference_type = 'WORK_ORDER'`、`reference_id = work_order_id`
- 退料时回补库存并写入 `RETURN` 流水；关联了 `product_id` 的工单完工时按 `completed_quantity` 将成品入库到 `主仓库` / `FINISHED` 批次并写入 `RECEIVE` 流水（由 `wo_work_order.finished_stock_posted` 保证只入库一次）

---

### 33. 限定范围 API 令牌表 sys_api_token

保存面向外部集成与服务账号的哈希 API 令牌，由 `V23__api_tokens.sql` 新增。明文令牌仅在创建时返回一次，数据库不保存明文。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| name | varchar(100) | 令牌展示名称 | NOT NULL |
| token_prefix | varchar(24) | 明文令牌前 16 位，用于识别 | NOT NULL |
| token_hash | char(64) | 明文令牌的 SHA-256 十六进制摘要 | NOT NULL, UNIQUE |
| scopes | varchar(1000) | 逗号分隔的权限码（来自 `sys_permission`） | NOT NULL |
| owner_user_id | bigint | 所有者 / 创建人用户 ID | NOT NULL |
| expires_at | datetime | 过期时间 | NOT NULL |
| revoked_at | datetime | 吊销时间；NULL 表示未吊销 | |
| last_used_at | datetime | 最近成功使用时间 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除标记 | DEFAULT 0 |
| version | int | 乐观锁版本号 | DEFAULT 0 |
| deleted_time | datetime | 删除时间 | |
| deleted_by | bigint | 删除人 ID | |

**索引**: `uk_api_token_hash` (token_hash)、`idx_api_token_owner` (owner_user_id)、`idx_api_token_expires` (expires_at)

**说明**:
- 明文格式为 `mes_pat_<base64url(32 字节随机数)>`，数据库仅保存 SHA-256 哈希
- 创建时会校验 scopes 必须是已启用的 `sys_permission` 权限码；API 令牌严格受所选 scopes 限制，且不能访问仅限角色的接口
- Java 服务每次请求都会校验数据库记录（过期、吊销、所有者状态、scopes）；网关校验缓存在 Redis `auth:api-token:<token_hash>` 中的活跃元数据
- 吊销会写入 `revoked_at` 并删除 Redis 缓存；详见 [API_TOKENS.zh-CN.md](API_TOKENS.zh-CN.md)

---

### 34. 审计日志表 sys_audit_log

用于认证、令牌生命周期、管理员操作、Webhook 配置与 AI 写操作确认的只追加结构化审计日志，由 `V24__audit_log.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| actor_user_id | bigint | 操作者用户ID（API 令牌为所有者ID） | |
| actor_name | varchar(100) | 操作者名称或令牌名称 | |
| actor_type | varchar(20) | USER / API_TOKEN / SYSTEM / ANONYMOUS | NOT NULL, DEFAULT 'USER' |
| action | varchar(100) | 点分动作码 | NOT NULL |
| resource_type | varchar(100) | 资源类型 | |
| resource_id | varchar(128) | 资源标识 | |
| result | varchar(20) | SUCCESS / FAILURE / DENIED / PENDING | NOT NULL, DEFAULT 'SUCCESS' |
| correlation_id | varchar(100) | 关联 / 链路ID | |
| ip_address | varchar(64) | 客户端IP地址 | |
| detail | text | 脱敏 JSON 元数据（绝不记录密钥） | |
| create_time | datetime | 事件时间 | DEFAULT CURRENT_TIMESTAMP |

**索引**: `idx_audit_action_time` (action, create_time)、`idx_audit_actor` (actor_user_id, create_time)、`idx_audit_resource` (resource_type, resource_id)、`idx_audit_time` (create_time)

**说明**: 应用层只追加；默认保留 180 天（`mes.audit.retention-days`）；详见 [AUDIT_LOG.zh-CN.md](AUDIT_LOG.zh-CN.md)。

---

### 35. 事务型 Outbox 事件表 sys_outbox_event

保存用于可靠 Webhook 扇出的规范事件信封，由 `V25__outbox_webhooks.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| event_id | varchar(64) | 事件 UUID | NOT NULL, UNIQUE |
| event_type | varchar(128) | 点分事件类型 | NOT NULL |
| aggregate_type | varchar(100) | 聚合类型 | |
| aggregate_id | varchar(128) | 聚合标识 | |
| correlation_id | varchar(100) | 关联ID | |
| envelope | longtext | 规范事件信封 JSON | NOT NULL |
| status | varchar(20) | PENDING / PUBLISHED / FAILED | NOT NULL, DEFAULT 'PENDING' |
| retry_count | int | 扇出重试次数 | NOT NULL, DEFAULT 0 |
| next_retry_at | datetime | 下次扇出时间 | |
| published_at | datetime | 扇出完成时间 | |
| last_error | varchar(500) | 最近扇出错误 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `uk_outbox_event_id` (event_id)、`idx_outbox_status_next` (status, next_retry_at)、`idx_outbox_type` (event_type)、`idx_outbox_create_time` (create_time)

---

### 36. Webhook 订阅表 sys_webhook_subscription

保存 Webhook 目标地址、事件过滤与 HMAC 签名密钥，由 `V25__outbox_webhooks.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| name | varchar(100) | 订阅名称 | NOT NULL |
| url | varchar(500) | 目标 HTTP(S) 地址 | NOT NULL |
| event_types | varchar(500) | 逗号分隔事件类型或 `*` | NOT NULL, DEFAULT '*' |
| secret | varchar(255) | HMAC 签名密钥（列表接口不返回） | NOT NULL |
| active | tinyint | 1 启用，0 停用 | NOT NULL, DEFAULT 1 |
| description | varchar(255) | 描述 | |
| create_by | bigint | 创建人用户ID | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | 逻辑删除标记 | NOT NULL, DEFAULT 0 |

**索引**: `idx_webhook_sub_active` (active, deleted)

---

### 37. Webhook 投递历史表 sys_webhook_delivery

保存每个订阅的投递尝试、HTTP 结果、重试计划与死信状态，由 `V25__outbox_webhooks.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| subscription_id | bigint | 订阅ID | NOT NULL |
| outbox_event_id | bigint | Outbox 事件ID | |
| event_id | varchar(64) | 事件 UUID | NOT NULL |
| event_type | varchar(128) | 事件类型 | NOT NULL |
| url | varchar(500) | 目标地址快照 | NOT NULL |
| request_body | longtext | 发送的规范信封 JSON | NOT NULL |
| status | varchar(20) | PENDING / SUCCESS / FAILED / DEAD | NOT NULL, DEFAULT 'PENDING' |
| attempt | int | 已尝试次数 | NOT NULL, DEFAULT 0 |
| max_attempts | int | 进入 DEAD 前的最大尝试次数 | NOT NULL, DEFAULT 5 |
| http_status | int | 最近 HTTP 状态码 | |
| error_message | varchar(500) | 最近错误信息 | |
| next_retry_at | datetime | 下次重试时间 | |
| last_attempt_at | datetime | 最近尝试时间 | |
| delivered_at | datetime | 成功投递时间 | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `idx_webhook_delivery_due` (status, next_retry_at)、`idx_webhook_delivery_sub` (subscription_id, create_time)、`idx_webhook_delivery_event` (event_id)

---

### 38. 用户权限覆盖表 sys_user_permission

在角色权限之上按用户追加 ALLOW / DENY 权限覆盖策略，由 `V26__user_permissions.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| user_id | bigint | 用户ID | NOT NULL |
| permission_code | varchar(100) | `sys_permission` 中的权限码 | NOT NULL |
| effect | varchar(10) | ALLOW / DENY（DENY 优先） | NOT NULL, DEFAULT 'ALLOW' |
| remark | varchar(255) | 原因或备注 | |
| create_by | bigint | 授权人用户ID | |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `uk_user_permission` (user_id, permission_code)、`idx_user_permission_user` (user_id)

---

### 39. 预测性维护建议表 ai_maintenance_proposal

保存预测性维护发现与审批决策，审批通过后自动创建维护工单，由 `V27__maintenance_proposals.sql` 新增。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键ID | PK, AUTO_INCREMENT |
| device_code | varchar(64) | 设备编码 | NOT NULL |
| device_name | varchar(128) | 设备名称 | |
| title | varchar(200) | 建议标题 | NOT NULL |
| description | text | 发现 / 原因描述 | |
| severity | varchar(20) | LOW / MEDIUM / HIGH | NOT NULL, DEFAULT 'MEDIUM' |
| suggested_action | varchar(500) | 建议维护措施 | |
| status | varchar(20) | PENDING / APPROVED / REJECTED | NOT NULL, DEFAULT 'PENDING' |
| work_order_id | bigint | 自动创建的维护工单ID | |
| create_by | bigint | 创建人用户ID | |
| decided_by | bigint | 审批 / 驳回人用户ID | |
| decided_at | datetime | 决策时间 | |
| decision_remark | varchar(500) | 决策备注 | |
| deleted | int | 逻辑删除标记 | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `idx_maint_proposal_status` (status, create_time)、`idx_maint_proposal_device` (device_code)、`idx_maint_proposal_wo` (work_order_id)

---

### 40. 孪生点位绑定表 twin_point_binding

把 PLC / 遥测点位键映射到 3D 孪生模型实例属性（M5），由 `V28__twin_point_binding.sql` 新增。运行时由 `TwinPointDispatcher`（挂在 `mes-device-data` Kafka 消费者主链路上）把启用中的绑定编译为内存快照，映射结果通过 `/ws/dashboard` 以 `twin.point.update` 广播。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键 ID | PK, AUTO_INCREMENT |
| device_id | varchar(64) | 设备编码（`dash_device_status.device_code`），或 `*` 匹配任意设备 | NOT NULL |
| point_key | varchar(128) | 点位键，例如 `holding:40001`、`db:1:0`、`mqtt:speed`、`temperature` | NOT NULL |
| model_instance_id | varchar(128) | 3D 孪生模型实例 ID（方案工位 ID） | NOT NULL |
| property | varchar(64) | 目标模型属性：`state` / `runState` / `speed` / `temperature` / `utilization` 等 | NOT NULL |
| value_type | varchar(16) | `number` / `boolean` / `string` / `enum` | NOT NULL, DEFAULT 'number' |
| mapping | json | 映射配置：`scale`、`offset`、`enumMap`、`enumDefault`、`bitIndex`、`min`、`max`、`trueValue`、`falseValue` | |
| enabled | tinyint(1) | 1 启用 / 0 禁用（仅启用项进入运行时快照） | NOT NULL, DEFAULT 1 |
| remark | varchar(255) | 备注 | |
| deleted | int | 逻辑删除标记（保持 0；CRUD 使用物理删除） | DEFAULT 0 |
| create_time | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `uk_twin_binding_point` (device_id, point_key, model_instance_id, property)、`idx_twin_binding_device` (device_id, enabled)、`idx_twin_binding_model` (model_instance_id)、`idx_twin_binding_property` (property)

**说明**：应用层校验与列约束一致（设备 ID / 点位键 / 模型实例 / 属性命名规则、mapping 字段与取值范围）；CRUD 变更会递增运行时快照版本号，下一条 Kafka 遥测到达时重新加载启用中的绑定。

---

### 41. 参数下发批次表 dispatch_batch

由 Scenario v1 文档派生的参数下发批次（M6）：记录生命周期状态（`DRAFT` / `DRY_RUN` / `APPROVED` / `DISPATCHING` / `COMPLETED` / `FAILED` / `ROLLED_BACK`）、审批人与只追加事件日志；由 `V29__dispatch_exceptions.sql` 新增并已合并进 `sql/init.sql`。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键 ID | PK, AUTO_INCREMENT |
| scenario_id | varchar(128) | 来源方案 ID | |
| scenario_json | longtext | 用于生成命令的 Scenario v1 文档快照 | |
| snapshot_id | varchar(128) | 可选仿真快照 ID | |
| version | int | 批次版本（按方案递增） | NOT NULL, DEFAULT 1 |
| status | varchar(20) | `DRAFT` / `DRY_RUN` / `APPROVED` / `DISPATCHING` / `COMPLETED` / `FAILED` / `ROLLED_BACK` | NOT NULL, DEFAULT 'DRAFT' |
| created_by | varchar(100) | 创建人 | |
| approved_by | varchar(100) | 审批人（`X-Approved-By` 或已认证用户） | |
| note | varchar(500) | 备注 | |
| events_json | longtext | 只追加的 JSON 事件数组（状态迁移 / 审计） | |
| created_at | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `idx_dispatch_batch_status` (status, created_at)、`idx_dispatch_batch_scenario` (scenario_id)

---

### 42. 参数下发命令表 dispatch_command

批次下每条可写设备点位一行；记录发送 / 回执 / 回读 / 错误状态，是回滚的最小单元（M6）；由 `V29__dispatch_exceptions.sql` 新增并已合并进 `sql/init.sql`。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键 ID | PK, AUTO_INCREMENT |
| batch_id | bigint | 所属 `dispatch_batch.id` | NOT NULL |
| device_id | varchar(64) | 目标设备 ID | NOT NULL |
| address | varchar(64) | 设备点位地址（如 `holding:40001`） | NOT NULL |
| data_type | varchar(20) | `UInt16` / `Int16` / `UInt32` / `Int32` / `Float32` / `Boolean` | NOT NULL, DEFAULT 'UInt16' |
| value_text | varchar(100) | 解析后的目标值（文本） | NOT NULL |
| previous_value_text | varchar(100) | 下发前原值（用于回滚；NULL 表示按类型默认值） | |
| status | varchar(20) | `PENDING` / `SENT` / `ACKED` / `FAILED` / `ROLLED_BACK` | NOT NULL, DEFAULT 'PENDING' |
| idempotency_key | varchar(160) | 发往设备网关的唯一幂等键（`dsp-<batchId>-<seq>`，回滚带 `-rb` 后缀） | NOT NULL, UNIQUE |
| sent_at | datetime | 发往设备网关的时间 | |
| acked_at | datetime | 设备网关确认时间 | |
| readback_value | varchar(100) | 写入后从设备回读的值 | |
| error_message | varchar(500) | 网关 / 设备错误信息 | |
| created_at | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `uk_dispatch_command_idem` (idempotency_key)、`idx_dispatch_command_batch` (batch_id, id)、`idx_dispatch_command_device` (device_id, address)

---

### 43. 下发白名单表 dispatch_whitelist

创建与干跑下发批次时校验的可写点位白名单（M6）；由 `V29__dispatch_exceptions.sql` 新增并已合并进 `sql/init.sql`。演示种子：`line-mes-01`、`PLC-01` 的启用行（`holding:*` / `coil:*`，以及 `PLC-01` 的 `holding:400*` UInt16），以及随仓库提供的参考场景 ID `scn_inspection_line`、`scn_machining_cell` 的 `holding:*` 行。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键 ID | PK, AUTO_INCREMENT |
| device_id | varchar(64) | 适用设备 ID | NOT NULL |
| address_pattern | varchar(100) | 精确地址或以 `*` 结尾的前缀（如 `holding:40001`、`holding:400*`、`holding:*`） | NOT NULL |
| data_type | varchar(20) | 允许的数据类型，`*` 表示任意 | NOT NULL, DEFAULT '*' |
| enabled | tinyint(1) | 1 启用 / 0 禁用 | NOT NULL, DEFAULT 1 |
| remark | varchar(255) | 备注 | |
| created_at | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `uk_dispatch_whitelist_device_pattern` (device_id, address_pattern)

---

### 44. 异常分级规则表 exception_rule

按优先级排序的异常分级规则（M6）：用扁平谓词 DSL 条件匹配事实，映射到 `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` 级别及动作开关；由 `V29__dispatch_exceptions.sql` 新增并已合并进 `sql/init.sql`。预置 4 条演示规则（id 1–4：严重设备告警自动处置、设备故障降级运行、质量不良率超阈值降级、订单延期人工介入）。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键 ID | PK, AUTO_INCREMENT |
| name | varchar(200) | 规则名称 | NOT NULL |
| priority | int | 数值越大优先级越高（相同则 id 小者优先） | NOT NULL, DEFAULT 100 |
| enabled | tinyint(1) | 1 启用 / 0 禁用 | NOT NULL, DEFAULT 1 |
| condition_json | text | 谓词 DSL 条件（JSON 对象） | NOT NULL |
| level | varchar(20) | `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` | NOT NULL, DEFAULT 'MANUAL' |
| action_config | text | 动作开关 JSON，如 `{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}` | |
| created_at | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `idx_exception_rule_enabled_priority` (enabled, priority)

---

### 45. 异常工单表 exception_case

一条已评估的异常工单（M6）：来源、事实、命中规则、分级级别 / 执行动作、状态、AI 建议与处理信息；由 `V29__dispatch_exceptions.sql` 新增并已合并进 `sql/init.sql`。

| 字段 | 类型 | 说明 | 约束 |
|-----|------|------|------|
| id | bigint | 主键 ID | PK, AUTO_INCREMENT |
| source_type | varchar(20) | `ALARM` / `QUALITY` / `DEVICE` / `MANUAL` | NOT NULL |
| source_id | varchar(128) | 来源实体 ID（告警 ID、工单 ID 等） | |
| device_id | varchar(64) | 关联设备 ID | |
| title | varchar(255) | 工单标题 | NOT NULL |
| detail | varchar(1000) | 工单详情 | |
| facts_json | text | 用于规则评估的事实（JSON 对象） | |
| rule_id | bigint | 命中的 `exception_rule.id`（NULL 表示默认兜底 MANUAL） | |
| level | varchar(20) | `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` | NOT NULL |
| action | varchar(20) | 执行动作（`AUTO_RESOLVE` / `DEGRADE` / `MANUAL`） | NOT NULL |
| status | varchar(20) | `OPEN` / `AUTO_RESOLVED` / `DEGRADED` / `ESCALATED` / `RESOLVED` | NOT NULL, DEFAULT 'OPEN' |
| ai_suggestion | text | AI / 规则生成的处置建议 | |
| handled_by | varchar(100) | 处理人（`system` 或用户） | |
| handled_at | datetime | 处理时间 | |
| created_at | datetime | 创建时间 | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | 更新时间 | ON UPDATE CURRENT_TIMESTAMP |

**索引**: `idx_exception_case_status` (status, created_at)、`idx_exception_case_level` (level)、`idx_exception_case_device` (device_id)

---

## 表关系图

```mermaid
erDiagram
    sys_user ||--o{ wo_work_order : "create_by"
    sys_user ||--o{ wo_work_report : "operator_id"
    sys_user ||--o{ ai_chat_conversations : "user_id"
    sys_user ||--o{ sys_api_token : "owner_user_id"
    sys_user ||--o{ sys_user_permission : "user_id"
    sys_user ||--o{ sys_audit_log : "actor_user_id"
    sys_webhook_subscription ||--o{ sys_webhook_delivery : "subscription_id"
    sys_outbox_event ||--o{ sys_webhook_delivery : "outbox_event_id"
    ai_maintenance_proposal }o--|| wo_work_order : "work_order_id"
    proc_template ||--o{ wo_work_order : "process_template_id"
    proc_template ||--o{ proc_parameter : "template_id"
    proc_template ||--o{ proc_step : "template_id"
    proc_step ||--o{ wo_schedule : "step_id"
    wo_work_order ||--o{ wo_work_report : "work_order_id"
    wo_work_order ||--o{ wo_material_issue : "work_order_id"
    material ||--o{ wo_material_issue : "material_id"
    material ||--o{ wo_work_order : "product_id"
    bom ||--o{ wo_work_order : "bom_id"
    wo_work_order ||--o{ wo_schedule : "work_order_id"
    wo_work_order ||--o{ wo_schedule_log : "work_order_id"
    wo_work_order ||--o{ qms_quality_record : "work_order_id"
    qms_quality_record ||--o{ qms_traceability : "sn"
    ai_chat_conversations ||--o{ ai_chat_messages : "conversation_id"
    material ||--o{ bom : "product_id"
    bom ||--o{ bom_item : "bom_id"
    material ||--o{ bom_item : "material_id"
    material ||--o{ inventory : "material_id"
    material ||--o{ inventory_transaction : "material_id"
    mes_production_line ||--o{ mes_workstation : "production_line_id"
    mes_production_line ||--o{ dash_device_status : "production_line_id"
    mes_workstation ||--o{ dash_device_status : "workstation_id"

    sys_user {
        bigint id PK
        varchar username
        varchar real_name
        varchar role
        int token_version
    }
    sys_api_token {
        bigint id PK
        varchar name
        char token_hash UK
        varchar scopes
        bigint owner_user_id FK
        datetime expires_at
    }
    sys_user_permission {
        bigint id PK
        bigint user_id FK
        varchar permission_code
        varchar effect
    }
    sys_audit_log {
        bigint id PK
        varchar actor_name
        varchar actor_type
        varchar action
        varchar result
    }
    sys_outbox_event {
        bigint id PK
        varchar event_id UK
        varchar event_type
        varchar status
    }
    sys_webhook_subscription {
        bigint id PK
        varchar name
        varchar url
        varchar event_types
        tinyint active
    }
    sys_webhook_delivery {
        bigint id PK
        bigint subscription_id FK
        varchar event_id
        varchar status
        int attempt
    }
    ai_maintenance_proposal {
        bigint id PK
        varchar device_code
        varchar title
        varchar severity
        varchar status
        bigint work_order_id FK
    }
    wo_work_order {
        bigint id PK
        varchar order_no UK
        varchar product_name
        int plan_quantity
        varchar status
        bigint create_by FK
        bigint process_template_id FK
        bigint product_id FK
        bigint bom_id FK
        tinyint finished_stock_posted
    }
    wo_work_report {
        bigint id PK
        bigint work_order_id FK
        bigint operator_id FK
        int report_quantity
        varchar audit_status
    }
    wo_material_issue {
        bigint id PK
        bigint work_order_id FK
        bigint material_id FK
        decimal required_quantity
        decimal issued_quantity
        decimal returned_quantity
        varchar unit
    }
    proc_template {
        bigint id PK
        varchar template_name
    }
    proc_parameter {
        bigint id PK
        bigint template_id FK
        varchar param_name
    }
    proc_step {
        bigint id PK
        bigint template_id FK
        varchar step_name
    }
    wo_schedule {
        bigint id PK
        bigint work_order_id FK
        bigint step_id FK
        bigint workstation_id FK
        varchar status
    }
    qms_quality_record {
        bigint id PK
        bigint work_order_id FK
        varchar sn
        varchar check_type
        varchar check_result
    }
    qms_traceability {
        bigint id PK
        varchar sn
        bigint work_order_id
        varchar process_step
        varchar quality_result
    }
    material {
        bigint id PK
        varchar material_code
        varchar material_name
        varchar material_type
    }
    bom {
        bigint id PK
        varchar bom_code
        bigint product_id FK
        varchar status
    }
    bom_item {
        bigint id PK
        bigint bom_id FK
        bigint material_id FK
        decimal quantity
    }
    inventory {
        bigint id PK
        bigint material_id FK
        varchar warehouse
        decimal quantity
        decimal available_quantity
    }
    mes_production_line {
        bigint id PK
        varchar line_code
        varchar line_name
    }
    mes_workstation {
        bigint id PK
        varchar workstation_code
        bigint production_line_id FK
        int capacity_per_hour
    }
    dash_device_status {
        bigint id PK
        varchar device_code
        varchar device_type
        varchar protocol
        bigint workstation_id FK
        bigint production_line_id FK
        varchar status
    }
    ai_chat_conversations {
        varchar id PK
        varchar user_id
    }
    ai_chat_messages {
        bigint id PK
        varchar conversation_id FK
        varchar role
        text content
    }
```

---

## 索引汇总

| 表名 | 索引名 | 列 |
|-----|-------|------|
| ai_analysis_history | idx_type | analysis_type |
| ai_analysis_history | idx_user_id | user_id |
| ai_chat_conversations | idx_update_time | update_time |
| ai_chat_conversations | idx_user_id | user_id |
| ai_chat_messages | idx_conversation_id | conversation_id |
| bom | uk_bom_code | bom_code, deleted |
| bom_item | idx_bom_id | bom_id |
| bom_item | idx_material_id | material_id |
| dash_alarm_event | idx_device_code | device_code |
| dash_alarm_event | idx_occurrence_time | occurrence_time |
| dash_alarm_event | idx_status | status |
| dash_device_status | idx_status | status |
| dash_device_status | uk_device_code | device_code, deleted |
| dash_oee_data | idx_device_date_hour | device_id, date_hour |
| dash_production_stats | idx_stat_date | stat_date |
| inventory | uk_material_warehouse | material_id, warehouse, batch_no |
| inventory_transaction | idx_batch_no | batch_no |
| inventory_transaction | idx_material_id | material_id |
| inventory_transaction | idx_transaction_no | transaction_no |
| material | uk_material_code | material_code, deleted |
| mes_production_line | uk_line_code | line_code |
| mes_shift | uk_shift_code | shift_code |
| mes_work_calendar | uk_work_date | work_date |
| mes_workstation | uk_workstation_code | workstation_code |
| proc_parameter | idx_template_id | template_id |
| proc_parameter | uk_template_parameter | template_id, param_name, deleted |
| proc_step | idx_template_id | template_id |
| proc_template | idx_status | status |
| proc_template | uk_template_code | template_code, deleted |
| qms_quality_record | idx_check_time | check_time |
| qms_quality_record | idx_sn | sn |
| qms_quality_record | idx_work_order_id | work_order_id |
| qms_traceability | idx_sn | sn |
| qms_traceability | idx_work_order_id | work_order_id |
| sys_api_token | idx_api_token_expires | expires_at |
| sys_api_token | idx_api_token_owner | owner_user_id |
| sys_api_token | uk_api_token_hash | token_hash |
| ai_maintenance_proposal | idx_maint_proposal_device | device_code |
| ai_maintenance_proposal | idx_maint_proposal_status | status, create_time |
| ai_maintenance_proposal | idx_maint_proposal_wo | work_order_id |
| sys_audit_log | idx_audit_action_time | action, create_time |
| sys_audit_log | idx_audit_actor | actor_user_id, create_time |
| sys_audit_log | idx_audit_resource | resource_type, resource_id |
| sys_audit_log | idx_audit_time | create_time |
| sys_menu | uk_menu_code | menu_code |
| sys_permission | uk_permission_code | permission_code |
| sys_outbox_event | idx_outbox_create_time | create_time |
| sys_outbox_event | idx_outbox_status_next | status, next_retry_at |
| sys_outbox_event | idx_outbox_type | event_type |
| sys_outbox_event | uk_outbox_event_id | event_id |
| sys_role | uk_role_code | role_code |
| sys_role_permission | idx_permission_id | permission_id |
| sys_role_permission | idx_role_id | role_id |
| sys_role_permission | uk_role_permission | role_id, permission_id |
| sys_user | idx_role_id | role_id |
| sys_user_permission | idx_user_permission_user | user_id |
| sys_user_permission | uk_user_permission | user_id, permission_code |
| sys_user | uk_employee_no | employee_no |
| sys_user | uk_username | username, deleted |
| sys_webhook_delivery | idx_webhook_delivery_due | status, next_retry_at |
| sys_webhook_delivery | idx_webhook_delivery_event | event_id |
| sys_webhook_delivery | idx_webhook_delivery_sub | subscription_id, create_time |
| sys_webhook_subscription | idx_webhook_sub_active | active, deleted |
| wo_material_issue | idx_wo_material_material | material_id |
| wo_material_issue | uk_wo_material | work_order_id, material_id |
| wo_schedule | idx_plan_time | planned_start, planned_end |
| wo_schedule | idx_work_order | work_order_id |
| wo_schedule | idx_workstation | workstation_id |
| wo_schedule_log | idx_create_time | create_time |
| wo_schedule_log | idx_work_order | work_order_id |
| wo_work_order | idx_create_time | create_time |
| wo_work_order | idx_status | status |
| wo_work_order | idx_wo_bom_id | bom_id |
| wo_work_order | idx_wo_product_id | product_id |
| wo_work_order | uk_order_no | order_no, deleted |
| wo_work_report | idx_report_time | report_time |
| wo_work_report | idx_work_order_id | work_order_id |
| wo_work_report | uk_work_report | work_order_id, report_time, deleted |

---

## 当前数据库状态

### 表记录数统计

全新导入 `sql/init.sql` 后（45 张表）：

| 表名 | 记录数 |
|-----|-------|
| ai_analysis_history | 0 |
| ai_chat_conversations | 0 |
| ai_chat_messages | 0 |
| bom | 1 |
| bom_item | 5 |
| dash_alarm_event | 0 |
| dash_device_status | 12 |
| dash_oee_data | 15 |
| dash_production_stats | 14 |
| dispatch_batch | 0 |
| dispatch_command | 0 |
| dispatch_whitelist | 7 |
| exception_case | 0 |
| exception_rule | 4 |
| inventory | 11 |
| inventory_transaction | 8 |
| material | 11 |
| mes_production_line | 2 |
| mes_shift | 2 |
| mes_work_calendar | 60 |
| mes_workstation | 4 |
| proc_parameter | 10 |
| proc_step | 17 |
| proc_template | 6 |
| qms_quality_record | 10 |
| qms_traceability | 4 |
| schema_migration_marker | 11 |
| ai_maintenance_proposal | 0 |
| sys_api_token | 0 |
| sys_audit_log | 0 |
| sys_menu | 0 |
| sys_permission | 30 |
| sys_role | 5 |
| sys_role_permission | 71 |
| sys_outbox_event | 0 |
| sys_user | 5 |
| sys_user_permission | 0 |
| sys_webhook_delivery | 0 |
| sys_webhook_subscription | 0 |
| twin_point_binding | 0 |
| wo_material_issue | 0 |
| wo_schedule | 0 |
| wo_schedule_log | 0 |
| wo_work_order | 8 |
| wo_work_report | 12 |

### 连接信息

- **Host**: localhost:3306 (Docker: mes-mysql:3306)
- **Database**: mes_db
- **User**: root
- **Password**: 由 `.env` / 环境变量 `MYSQL_ROOT_PASSWORD` / `MYSQL_PASSWORD` 注入（无默认值）

### 常用查询

```sql
-- 查看所有表
SHOW TABLES;

-- 查看质检记录
SELECT id, sn, check_type, check_result FROM qms_quality_record LIMIT 10;

-- 查看工单
SELECT id, order_no, product_name, status FROM wo_work_order LIMIT 10;

-- 查看工艺模板
SELECT id, template_name, template_code, status FROM proc_template;
```

---

## 示例种子数据

`sql/init.sql` 自带可直接运行的演示数据：5 个用户（`admin / admin123`）、30 条权限码、5 个内置角色的 71 条角色权限分配、8 个工单、12 条报工记录、6 个工艺模板、10 个工艺参数、17 条工序步骤、4 个工位 / 2 条生产线、1 个 BOM 及 5 条明细、11 个物料、11 条库存、8 条库存流水、12 条设备状态、15 条 OEE 数据、14 条生产统计、10 条质检记录、4 条追溯记录、60 天工作日历、2 个班次、7 条下发白名单（演示设备与随仓库提供的参考场景 ID）与 4 条异常分级规则。`wo_material_issue`、`sys_api_token`、`sys_audit_log`、`sys_outbox_event`、`sys_webhook_subscription`、`sys_webhook_delivery`、`sys_user_permission`、`ai_maintenance_proposal`、`twin_point_binding`、`dispatch_batch`、`dispatch_command` 与 `exception_case` 初始为空（不预置 API 令牌与 Webhook 订阅）；工单可在创建时或 `CREATED` 状态下关联产品物料与 BOM。具体记录可通过上方常用查询查看或直接查阅 `sql/init.sql`。

---

## 版本历史

> **执行方式**：全新库先执行 `sql/init.sql`（全量最新 schema + 种子数据），旧库升级按 `V*.sql` 版本号升序执行 `V2 ~ V29`。
> **幂等性**：V2/V4/V5.5/V9/V14/V16/V17/V18/V20/V21 使用存储过程或存在性判断（列/索引存在即跳过），V6/V7/V8 使用 `CREATE TABLE IF NOT EXISTS` / 去重插入；V19 条件新增 `bom_item.update_time`、规范旧物料类型并同步状态/字段注释；V20 条件新增工单产品/BOM 关联列与索引并创建 `wo_material_issue`；V21 条件新增 `sys_user.token_version`，并补齐 `basic:view` / `inventory:view` 权限及角色分配；V22 条件新增 `dash_device_status.protocol`；V23 对 `sys_api_token` 使用 `CREATE TABLE IF NOT EXISTS` 并以 `INSERT IGNORE` 写入标记；V24/V25/V26/V27/V28/V29 使用 `CREATE TABLE IF NOT EXISTS` 创建 `sys_audit_log`、Outbox/Webhook 表、`sys_user_permission`、`ai_maintenance_proposal`、`twin_point_binding`、`dispatch_batch`、`dispatch_command`、`dispatch_whitelist`、`exception_rule` 与 `exception_case` 并写入标记/种子，**全部脚本可安全重复执行**。
> **注意**：V9 已移除"统一重置所有用户密码为 admin123"的破坏性语句；V18 新增的 `wo_work_report.audit_*` 字段默认将历史报工视为 `APPROVED`；V19 统一 `material_type` 编码（`RAW/SEMI/FINISHED/SUPPLY`）、补齐 `bom_item.update_time`，并使状态注释与后端校验规则一致；V20 将工单关联到产品物料与 BOM，并新增 `wo_material_issue` 及完工成品入库标记；V21 新增 `sys_user.token_version` 实现旧 Token 立即吊销，并新增 `basic:view` / `inventory:view` 读权限；V22 新增 `dash_device_status.protocol`；V23 新增 `sys_api_token` 支持限定范围的集成令牌；V24 新增 `sys_audit_log`；V25 新增 Outbox 与 Webhook 表；V26 新增用户权限覆盖表；V27 新增预测性维护建议表；V28 新增 `twin_point_binding` 支持 PLC/遥测点位 → 3D 孪生模型属性绑定；V29 新增参数下发（`dispatch_batch`、`dispatch_command`、`dispatch_whitelist` 及演示白名单种子）与异常分级（`exception_rule` 含 4 条演示规则、`exception_case`）。

| 版本 | 日期 | 说明 |
|-----|------|------|
| V1 | 初始创建 | 基础表结构 |
| V2 | 2026-04-06 | 添加 deleted_time, deleted_by 字段（幂等） |
| V3 | 2026-04-10 | 完善质量管理表结构和示例数据 |
| V3.1 | 2026-04-10 | 修复中文乱码，添加测试数据 |
| V4 | 2026-04-13 | 权限增强（sys_role, sys_permission, sys_menu, sys_role_permission）（幂等） |
| V5 | 2026-05-02 | 告警事件表（`dash_alarm_event`） |
| V5.5 | 2026-07-27 | 修复唯一约束复合索引（uk_username 等升级为 (字段, deleted)；修正 proc_parameter.param_name / wo_work_report.report_time 列名，幂等） |
| V6 | 2026-07-28 | BOM/物料/库存表、测试数据（库存种子固定 batch_no='INIT-BATCH' 保证唯一键去重；交易流水 NOT EXISTS 防重复） |
| V7 | 2026-07-28 | AI对话历史（ai_chat_conversations + ai_chat_messages，CREATE IF NOT EXISTS 不再 DROP） |
| V8 | 2026-08-02 | AI分析历史（ai_analysis_history，同上） |
| V9 | 2026-08-02 | Schema补齐: sys_user (nickname/avatar/employee_no/department/position/manager_id/hire_date/role_id), sys_permission(icon), sys_role_permission(sort), uk_username→(username,deleted), init.sql 完善（幂等；已移除"统一重置密码为 admin123"） |
| V10 | 2026-08-12 | 排产看板: wo_work_order 增加 sort_order（设备内排产顺序）（幂等） |
| V10.1 | 2026-08-12 | 排产演示数据: 加工类工单补充计划时间 |
| V11 | 2026-08-13 | APS 排程: mes_shift 班次 / mes_work_calendar 工作日历 / wo_schedule 工序级排产明细 / wo_schedule_log 变更日志 / mes_workstation 产能+瓶颈列 / proc_step 工序种子（幂等：表 IF NOT EXISTS、列条件添加、种子按 template_id+step_no 去重）/ 工单关联工艺模板 |
| V12 | 2026-08-13 | 排产看板权限: 菜单(planning) + 权限码(planning:view / planning:edit) + 角色分配 |
| V13 | 2026-08-14 | 补齐 sys_permission 权限码（workorder:view 等 19 条，与 init.sql 对齐）+ 5 个角色重新分配权限；修复旧库权限码缺失导致菜单/按钮被隐藏的问题 |
| V14 | 2026-08-17 | 为 `dash_device_status` 新增 `device_type` 设备类型字段（幂等） |
| V15 | 2026-12-18 | 修复旧版 V3 造成的 `qms_quality_record` / `qms_traceability` 结构漂移并补齐唯一键（幂等） |
| V16 | 2026-12-18 | `sys_user.settings` 独立列，个人设置不再复用 `avatar`（幂等） |
| V17 | 2026-12-18 | 修复旧版 V5 建表后漏掉的 `dash_alarm_event.level` 列（幂等） |
| V18 | 2026-12-18 | `wo_work_report` 新增 `audit_status` / `audit_remark` / `audit_by` / `audit_time` 报工审核字段，历史记录默认标记为 `APPROVED`（幂等） |
| V19 | 2026-12-20 | 新增 `bom_item.update_time`；将旧中文 `material_type` 规范为 `RAW/SEMI/FINISHED/SUPPLY`；对齐 `bom` / `mes_production_line` / `mes_workstation` 状态与 `inventory_transaction.reference_type` 注释；确保升级路径存在 `schema_migration_marker`（幂等） |
| V20 | 2026-12-21 | 为 `wo_work_order` 新增 `product_id` / `bom_id` / `finished_stock_posted` 及索引；创建 `wo_material_issue` 记录工单领料 / 退料汇总（幂等） |
| V21 | 2026-12-22 | 新增 `sys_user.token_version` 实现旧 Token 立即吊销；新增 `basic:view` / `inventory:view` 读权限及内置角色分配（幂等） |
| V22 | 2026-12-22 | 为 `dash_device_status` 新增 `protocol` 字段记录设备接入协议（MQTT / MODBUS_TCP / OPC_UA / SECS_GEM / HTTP / 自定义；幂等） |
| V23 | 2026-12-23 | 创建 `sys_api_token` 表支持限定范围的 API 令牌（哈希存储、前缀、scopes、过期、吊销、最近使用时间；幂等） |
| V24 | 2026-12-23 | 创建 `sys_audit_log` 只追加审计日志表及动作 / 操作者 / 资源 / 时间索引（幂等） |
| V25 | 2026-12-23 | 创建 `sys_outbox_event`、`sys_webhook_subscription`、`sys_webhook_delivery` 支持签名 Webhook 投递（幂等） |
| V26 | 2026-12-24 | 创建 `sys_user_permission` 支持按用户 ALLOW / DENY 权限覆盖（幂等） |
| V27 | 2026-12-24 | 创建 `ai_maintenance_proposal` 支持预测性维护审批流程（幂等） |
| V28 | 2026-12-25 | 创建 `twin_point_binding` 支持 PLC / 遥测点位 → 3D 孪生模型属性绑定与映射配置（M5，幂等） |
| V29 | 2026-12-25 | 创建 `dispatch_batch`、`dispatch_command`、`dispatch_whitelist`、`exception_rule` 与 `exception_case`；以 `INSERT IGNORE` 预置演示白名单（演示设备 + 随仓库提供的参考场景 ID）与 4 条演示异常规则（M6，幂等；已合并进 `sql/init.sql`） |

---

*最后更新: 2026-12-25*
