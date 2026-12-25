**English** | [简体中文](DATABASE.zh-CN.md)

# Virtual Path MES Database Design Document

## Database Overview

- **Database name**: mes_db
- **Character set**: utf8mb4
- **Storage engine**: InnoDB

---

## Table Structure Overview

### 1. User Table sys_user

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| username | varchar(50) | Username | NOT NULL, UNIQUE |
| password | varchar(255) | Password | NOT NULL |
| real_name | varchar(50) | Real name | |
| nickname | varchar(50) | Nickname | |
| phone | varchar(20) | Phone number | |
| email | varchar(100) | Email | |
| avatar | varchar(255) | Avatar URL | |
| settings | text | Personal settings JSON (appearance / language / notifications / data preferences) | |
| employee_no | varchar(50) | Employee number | UNIQUE |
| department | varchar(50) | Department | |
| position | varchar(50) | Position | |
| manager_id | bigint | Direct manager ID | |
| hire_date | date | Hire date | |
| status | int | Status: 1 active, 0 inactive | DEFAULT 1 |
| role | varchar(20) | Role string | DEFAULT 'USER' |
| role_id | bigint | Role ID (references sys_role) | INDEX |
| token_version | int | Token version: incremented on password reset/change, role or status change to revoke all existing tokens | NOT NULL, DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

**Indexes**: `uk_username` (username, deleted), `uk_employee_no` (employee_no), `idx_role_id` (role_id)

> **Password storage specification**: The `password` field uniformly stores a BCrypt hash (`$2a$10$` prefix, Spring Security `BCryptPasswordEncoder` format); plaintext is forbidden from being stored in the database. The hashes in the seed data (5 users such as admin, all with password `admin123`) are real, verifiable hashes. Login, registration, and password changes all use BCrypt encryption (the plaintext fallback branch has been removed from login).

---

### 2. Role Table sys_role

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| role_name | varchar(50) | Role name | NOT NULL |
| role_code | varchar(50) | Role code | NOT NULL, UNIQUE |
| description | varchar(255) | Role description | |
| sort | int | Sort order | DEFAULT 0 |
| status | int | Status: 1 enabled, 0 disabled | DEFAULT 1 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

---

### 3. Permission Table sys_permission

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| permission_name | varchar(100) | Permission name | NOT NULL |
| permission_code | varchar(100) | Permission code | NOT NULL, UNIQUE |
| permission_type | varchar(20) | Type: MENU/BUTTON/API | NOT NULL |
| parent_id | bigint | Parent permission ID | DEFAULT 0 |
| path | varchar(255) | Route path | |
| icon | varchar(50) | Icon | |
| sort | int | Sort order | DEFAULT 0 |
| status | int | Status: 1 enabled, 0 disabled | DEFAULT 1 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

> **V21 read permissions**: `basic:view` protects production line / workstation / material / BOM / shift-calendar read APIs, and `inventory:view` protects inventory read APIs; built-in roles are seeded as ADMIN (all), MANAGER (both), ENGINEER (both), USER (`basic:view`), QC (`basic:view`).

---

### 4. Menu Table sys_menu

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| menu_name | varchar(50) | Menu name | NOT NULL |
| menu_code | varchar(50) | Menu code | NOT NULL, UNIQUE |
| parent_id | bigint | Parent menu ID | DEFAULT 0 |
| path | varchar(255) | Route path | |
| component | varchar(255) | Component path | |
| icon | varchar(50) | Icon | |
| sort | int | Sort order | DEFAULT 0 |
| visible | int | Visible: 1 yes, 0 no | DEFAULT 1 |
| status | int | Status: 1 enabled, 0 disabled | DEFAULT 1 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

---

### 5. Role-Permission Association Table sys_role_permission

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| role_id | bigint | Role ID | NOT NULL, INDEX |
| permission_id | bigint | Permission ID | NOT NULL, INDEX |
| sort | int | Sort order | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

---

### 6. Work Order Table wo_work_order

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| order_no | varchar(50) | Work order number | NOT NULL, UNIQUE |
| product_name | varchar(100) | Product name | NOT NULL |
| product_model | varchar(100) | Product model | |
| plan_quantity | int | Planned quantity | NOT NULL |
| completed_quantity | int | Completed quantity | DEFAULT 0 |
| status | varchar(20) | Status | NOT NULL |
| workstation_id | bigint | Workstation ID | |
| process_template_id | bigint | Process template ID | |
| product_id | bigint | Linked product material ID (references `material.id`) | |
| bom_id | bigint | Linked BOM ID (references `bom.id`); material issue requirements are calculated from this BOM | |
| finished_stock_posted | tinyint | Whether finished goods were posted to stock on completion: 1 yes, 0 no | NOT NULL, DEFAULT 0 |
| priority | varchar(20) | Priority | DEFAULT 'MEDIUM' |
| sort_order | int | Scheduling order within the same device (0 = unscheduled) | NOT NULL, DEFAULT 0 |
| planned_start_time | datetime | Planned start time | |
| planned_end_time | datetime | Planned end time | |
| actual_start_time | datetime | Actual start time | |
| actual_end_time | datetime | Actual end time | |
| remark | varchar(500) | Remark | |
| create_by | bigint | Created by ID | |
| issue_by | bigint | Issued by ID | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

**Status enum**: CREATED / ISSUED / IN_PRODUCTION / PENDING_QC / COMPLETED / CLOSED

**Indexes**: `uk_order_no` (order_no, deleted), `idx_status` (status), `idx_create_time` (create_time), `idx_wo_product_id` (product_id, added in V20), `idx_wo_bom_id` (bom_id, added in V20)

---

### 7. Work Report Table wo_work_report

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | Work order ID | NOT NULL |
| device_id | bigint | Device ID | |
| operator_id | bigint | Operator ID | |
| report_quantity | int | Reported quantity | NOT NULL |
| qualified_quantity | int | Qualified quantity | |
| defective_quantity | int | Defective quantity | DEFAULT 0 |
| report_time | datetime | Report time | NOT NULL |
| sn_start | varchar(100) | Serial number start | |
| sn_end | varchar(100) | Serial number end | |
| remark | varchar(500) | Remark | |
| audit_status | varchar(20) | Audit status: PENDING / APPROVED / REJECTED | NOT NULL, DEFAULT 'APPROVED' |
| audit_remark | varchar(500) | Audit remark | |
| audit_by | bigint | Reviewer ID | |
| audit_time | datetime | Audit time | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

**Indexes**:
- `idx_work_order_id` (work_order_id)
- `idx_report_time` (report_time)
- `uk_work_report` (work_order_id, report_time, deleted) — V5.5 composite unique index

---

### 8. Process Template Table proc_template

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| template_name | varchar(100) | Template name | NOT NULL |
| template_code | varchar(50) | Template code | NOT NULL, UNIQUE (template_code, deleted) |
| product_model | varchar(100) | Applicable product model | |
| status | varchar(20) | Status | DEFAULT 'DRAFT' |
| description | varchar(500) | Description | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| version | int | Optimistic lock | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |

**Status enum**: DRAFT / PUBLISHED

---

### 9. Process Parameter Table proc_parameter

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| template_id | bigint | Template ID | NOT NULL |
| param_name | varchar(100) | Parameter name | NOT NULL |
| param_code | varchar(50) | Parameter code | NOT NULL |
| param_value | varchar(100) | Parameter value (default value) | |
| unit | varchar(20) | Unit | |
| min_value | double | Minimum value | |
| max_value | double | Maximum value | |
| sort_order | int | Sort order | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| version | int | Optimistic lock | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |

**Indexes**:
- `idx_template_id` (template_id)
- `uk_template_parameter` (template_id, param_name, deleted) — V5.5 composite unique index

---

### 10. Process Step Table proc_step

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| template_id | bigint | Template ID | NOT NULL |
| step_no | int | Step number | NOT NULL, DEFAULT 1 |
| step_name | varchar(100) | Step name | NOT NULL |
| step_desc | varchar(500) | Step description | |
| duration_min | int | Standard duration (minutes) | |
| sequence | int | Execution order | NOT NULL, DEFAULT 1 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |

**Indexes**:
- `idx_template_id` (template_id)

**Description**: List of process steps for a process template, ordered by `sequence` ascending; cascade-copied when a template is copied (`POST /process/template/{id}/copy`); steps can only be added, deleted, or modified when the template is in DRAFT status (enforced by `assertTemplateEditable`)

---

### 11. Production Line Table mes_production_line

Production line master data; workstations and device status records reference production lines.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| line_code | varchar(50) | Production line code | NOT NULL |
| line_name | varchar(100) | Production line name | NOT NULL |
| status | varchar(20) | Status: NORMAL/STOPPED | DEFAULT 'NORMAL' |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `uk_line_code` (line_code)

---

### 12. Workstation Table mes_workstation

Workstation master data including hourly capacity and bottleneck flag used by APS scheduling (fields added in V11).

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| workstation_code | varchar(50) | Workstation code | NOT NULL |
| workstation_name | varchar(100) | Workstation name | NOT NULL |
| production_line_id | bigint | Production line ID |  |
| status | varchar(20) | Status: IDLE/RUNNING/STOPPED | DEFAULT 'IDLE' |
| capacity_per_hour | int | Hourly capacity (pieces) | NOT NULL, DEFAULT 100 |
| is_bottleneck | tinyint | Whether bottleneck device (1 = yes) | NOT NULL, DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `uk_workstation_code` (workstation_code)

---

### 13. Scheduling Shift Table mes_shift

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| shift_code | varchar(20) | Shift code: DAY/NIGHT | NOT NULL, UNIQUE |
| shift_name | varchar(50) | Shift name | NOT NULL |
| start_time | time | Start time | NOT NULL |
| end_time | time | End time | NOT NULL |
| is_work | tinyint | Available for scheduling: 1 yes, 0 no | DEFAULT 1 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Seed data**: DAY day shift 08:00-18:00 / NIGHT night shift 20:00-06:00 (overnight shift; scheduling automatically handles crossing midnight)

---

### 14. Scheduling Work Calendar Table mes_work_calendar

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| work_date | date | Date | NOT NULL, UNIQUE |
| is_workday | tinyint | Is workday: 1 yes, 0 no | DEFAULT 1 |
| remark | varchar(200) | Remark (e.g. holidays) | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |

**Description**: Workday constraint for automatic scheduling and conflict detection; V11 initializes 60 calendar days starting from the current date (weekends are non-working days)

---

### 15. Scheduling Detail Table wo_schedule (Step-Level)

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID (snowflake) | PK |
| work_order_id | bigint | Work order ID | NOT NULL, INDEX |
| step_id | bigint | Process step ID (proc_step) | |
| step_no | int | Step number | NOT NULL, DEFAULT 1 |
| step_name | varchar(100) | Step name | |
| workstation_id | bigint | Device ID | NOT NULL, INDEX |
| duration_min | int | Planned duration (minutes) | NOT NULL, DEFAULT 60 |
| planned_start | datetime | Planned start | NOT NULL, INDEX |
| planned_end | datetime | Planned end | NOT NULL, INDEX |
| sort_order | int | Order within the same device | DEFAULT 0 |
| status | varchar(20) | Scheduling status: PLANNED/FROZEN/RELEASED/HOLD | NOT NULL, DEFAULT 'PLANNED' |
| bottleneck | tinyint | Whether bottleneck step | DEFAULT 0 |
| operator_id | bigint | Scheduler | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |

**Indexes**: `idx_work_order` (work_order_id), `idx_workstation` (workstation_id), `idx_plan_time` (planned_start, planned_end)

**Status enum**: PLANNED scheduled / FROZEN frozen / RELEASED released / HOLD on hold

**Description**: Core table of the scheduling board; each work order is split into multiple rows according to the process template (one row per step); frozen/released steps cannot be dragged or adjusted; `move` supports moving a single step or the whole work order and switching between devices

---

### 16. Scheduling Change Log Table wo_schedule_log

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | Work order ID | INDEX |
| schedule_id | bigint | Scheduling detail ID | |
| action | varchar(30) | Operation: AUTO_PLAN/REPLAN/MOVE/SWAP/RESIZE/FREEZE/UNFREEZE/RELEASE/HOLD/UNDO/ASSIGN/UNASSIGN | NOT NULL |
| action_desc | varchar(500) | Operation description | |
| before_json | text | Snapshot before operation | |
| after_json | text | Snapshot after operation | |
| operator_id | bigint | Operator | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |

**Indexes**: `idx_work_order` (work_order_id), `idx_create_time` (create_time)

**Description**: Data source for the "Change Log" tab of the board, recording an audit trail of all scheduling operations; time uses application local time (to avoid the 8-hour offset caused by MySQL's UTC timezone)

---

### 17. Material Master Table material

Material master data used by BOM, inventory and production.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| material_code | varchar(50) | Material code | NOT NULL |
| material_name | varchar(200) | Material name | NOT NULL |
| material_type | varchar(50) | Material type: RAW/SEMI/FINISHED/SUPPLY (legacy Chinese values are migrated to these codes) | NOT NULL |
| unit | varchar(20) | Unit (default: 个) | NOT NULL, DEFAULT '个' |
| spec | varchar(200) | Specification / model |  |
| default_price | decimal(12,2) | Default unit price | DEFAULT 0.00 |
| min_stock | decimal(12,2) | Minimum stock | DEFAULT 0.00 |
| max_stock | decimal(12,2) | Maximum stock | DEFAULT 0.00 |
| status | varchar(20) | Status: ACTIVE/INACTIVE | NOT NULL, DEFAULT 'ACTIVE' |
| description | text | Material description |  |
| deleted | tinyint | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `uk_material_code` (material_code, deleted)

---

### 18. BOM Table bom

BOM header; line items are stored in `bom_item`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| bom_code | varchar(50) | BOM code | NOT NULL |
| bom_name | varchar(200) | BOM name | NOT NULL |
| product_id | bigint | Finished product material ID | NOT NULL |
| product_quantity | decimal(12,2) | Finished product quantity | NOT NULL, DEFAULT 1.00 |
| version | varchar(20) | Version | NOT NULL, DEFAULT 'V1.0' |
| status | varchar(20) | Status: DRAFT/VALIDATED/PUBLISHED/RELEASED | NOT NULL, DEFAULT 'DRAFT' |
| description | text | BOM description |  |
| deleted | tinyint | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| create_by | bigint | Created by ID |  |
| update_by | bigint | Updated by ID |  |

**Indexes**: `uk_bom_code` (bom_code, deleted)

---

### 19. BOM Item Table bom_item

BOM line items referencing material master data.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| bom_id | bigint | BOM ID | NOT NULL |
| material_id | bigint | Material ID | NOT NULL |
| quantity | decimal(12,4) | Quantity used | NOT NULL |
| unit | varchar(20) | Unit |  |
| scrap_rate | decimal(5,2) | Scrap rate (%) | DEFAULT 0.00 |
| sequence | int | Process sequence | DEFAULT 0 |
| remark | varchar(500) | Remark |  |
| deleted | tinyint | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time (added in V19 for `BaseEntity` compatibility) | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `idx_bom_id` (bom_id), `idx_material_id` (material_id)

---

### 20. Inventory Table inventory

Current stock per material / warehouse / batch; `available_quantity` is a database generated column.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| material_id | bigint | Material ID | NOT NULL |
| warehouse | varchar(50) | Warehouse (default: main warehouse) | DEFAULT '主仓库' |
| batch_no | varchar(100) | Batch number |  |
| quantity | decimal(12,2) | Current quantity | NOT NULL, DEFAULT 0.00 |
| locked_quantity | decimal(12,2) | Locked quantity | NOT NULL, DEFAULT 0.00 |
| available_quantity | decimal(12,2) | Available quantity (generated column = quantity - locked_quantity; read-only) | GENERATED ALWAYS AS (quantity - locked_quantity) STORED |
| last_transaction_time | datetime | Last transaction time |  |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_material_warehouse` (material_id, warehouse, batch_no)

---

### 21. Inventory Transaction Table inventory_transaction

Inventory transaction ledger for inbound, outbound and adjustment traceability.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| transaction_no | varchar(50) | Transaction number | NOT NULL |
| material_id | bigint | Material ID | NOT NULL |
| transaction_type | varchar(30) | Type: RECEIVE/ISSUE/TRANSFER/ADJUST/RETURN | NOT NULL |
| quantity | decimal(12,2) | Quantity (positive = inbound, negative = outbound) | NOT NULL |
| balance_after | decimal(12,2) | Balance after transaction | NOT NULL |
| batch_no | varchar(100) | Batch number |  |
| reference_type | varchar(50) | Reference type: WORK_ORDER/BOM/QC/ADJUST (`ADJUST` is used for inventory adjustments) |  |
| reference_id | bigint | Reference ID |  |
| remark | varchar(500) | Remark |  |
| create_by | bigint | Created by ID |  |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |

**Indexes**: `idx_batch_no` (batch_no), `idx_material_id` (material_id), `idx_transaction_no` (transaction_no)

---

### 22. Quality Inspection Record Table qms_quality_record

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | Work order ID | |
| work_order_no | varchar(50) | Work order number | |
| sn | varchar(100) | Product serial number SN | |
| device_id | bigint | Device ID | |
| workstation_id | bigint | Workstation ID | |
| operator_id | bigint | Operator ID | |
| check_type | varchar(20) | Inspection type: IPQC/FQC/OQC (Chinese aliases 巡检/首检/终检 accepted) | |
| check_result | varchar(20) | Inspection result: PENDING/PASSED/FAILED/REWORK (legacy PASS/FAIL accepted) | |
| defect_type | varchar(50) | Defect type | |
| defect_desc | varchar(500) | Defect description | |
| check_time | datetime | Inspection time | |
| remark | varchar(500) | Remark | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |
| version | int | Optimistic lock | DEFAULT 0 |

**Inspection types**: IPQC / FQC / OQC (Chinese aliases 巡检 / 首检 / 终检 accepted)
**Inspection results**: PENDING / PASSED / FAILED / REWORK (legacy PASS / FAIL accepted)

**Indexes**:
- `idx_work_order_id` (work_order_id)
- `idx_sn` (sn)
- `idx_check_time` (check_time)

---

### 23. Traceability Record Table qms_traceability

Traceability snapshot per product SN and process step; supports forward trace by SN and reverse trace by work order.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| sn | varchar(100) | Product serial number (SN) | NOT NULL |
| work_order_id | bigint | Work order ID | NOT NULL |
| process_step | varchar(50) | Process step |  |
| material_batch_no | varchar(50) | Material batch number |  |
| equipment_id | bigint | Equipment ID |  |
| operator_id | bigint | Operator ID |  |
| param_snapshot | text | Process parameter snapshot (JSON) |  |
| quality_result | varchar(20) | Quality result |  |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `idx_sn` (sn), `idx_work_order_id` (work_order_id)

---

### 24. Device Status Table dash_device_status

Device master and real-time status; updated by dashboard simulation and Kafka device-data consumption.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| device_code | varchar(50) | Device code | NOT NULL |
| device_name | varchar(100) | Device name |  |
| device_type | varchar(50) | Device type |  |
| protocol | varchar(32) | Access protocol: MQTT / MODBUS_TCP / OPC_UA / SECS_GEM / HTTP / custom |  |
| status | varchar(20) | Status: ONLINE/OFFLINE/MAINTENANCE/ALARM |  |
| temperature | double | Temperature |  |
| speed | double | Speed |  |
| last_heartbeat | datetime | Last heartbeat time |  |
| workstation_id | bigint | Workstation ID |  |
| production_line_id | bigint | Production line ID |  |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `idx_status` (status), `uk_device_code` (device_code, deleted)

---

### 25. Alarm Event Table dash_alarm_event

Device alarm event records, written by consuming .NET gateway status change messages via Kafka `mes-alarm-event` (`KafkaAlarmEventConsumer`); they can also be manually created through the `/alarm` REST API.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| alarm_code | varchar(64) | Alarm code | |
| message | text | Alarm message | |
| level | varchar(32) | Level: CRITICAL/WARNING/INFO | DEFAULT 'WARNING' |
| alarm_type | varchar(64) | Alarm type | |
| device_code | varchar(64) | Device code | INDEX |
| device_name | varchar(128) | Device name | |
| status | varchar(32) | Status: ACTIVE/ACKNOWLEDGED/RESOLVED | DEFAULT 'ACTIVE' |
| occurrence_time | datetime | Occurrence time | INDEX |
| ack_time | datetime | Acknowledgment time | |
| ack_user | varchar(64) | Acknowledged by | |
| resolve_time | datetime | Resolution time | |
| resolve_user | varchar(64) | Resolved by | |
| remarks | text | Remarks | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleted by ID | |

**Data pipeline**: MQTT `mes/device/{id}/status` → .NET gateway → Kafka `mes-alarm-event` → `KafkaAlarmEventConsumer` → this table + synchronously updates `dash_device_status.status`

---

### 26. Production Statistics Table dash_production_stats

Production statistics by date, workstation and work order.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| stat_date | varchar(10) | Statistics date (yyyy-MM-dd) | NOT NULL |
| workstation_id | bigint | Workstation ID |  |
| work_order_id | bigint | Work order ID |  |
| plan_quantity | int | Planned quantity | DEFAULT 0 |
| completed_quantity | int | Completed quantity | DEFAULT 0 |
| qualified_quantity | int | Qualified quantity | DEFAULT 0 |
| defective_quantity | int | Defective quantity | DEFAULT 0 |
| oee_rate | double | OEE rate |  |
| availability_rate | double | Availability rate |  |
| performance_rate | double | Performance rate |  |
| quality_rate | double | Quality rate |  |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `idx_stat_date` (stat_date)

---

### 27. OEE Data Table dash_oee_data

Hourly OEE and availability / performance / quality metrics per device.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| device_id | bigint | Device ID |  |
| date_hour | varchar(13) | Hour bucket (yyyy-MM-dd-HH) | NOT NULL |
| available_time | bigint | Available time (ms) | DEFAULT 0 |
| run_time | bigint | Run time (ms) | DEFAULT 0 |
| downtime | bigint | Downtime (ms) | DEFAULT 0 |
| total_products | int | Total products | DEFAULT 0 |
| good_products | int | Good products | DEFAULT 0 |
| defective_products | int | Defective products | DEFAULT 0 |
| ideal_cycle_time | double | Ideal cycle time |  |
| oee | double | OEE |  |
| availability | double | Availability |  |
| performance | double | Performance |  |
| quality | double | Quality |  |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | DEFAULT CURRENT_TIMESTAMP, ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete (0 = active, 1 = deleted) | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time |  |
| deleted_by | bigint | Deleted by ID |  |

**Indexes**: `idx_device_date_hour` (device_id, date_hour)

---

### 28. AI Conversation Record Table ai_chat_conversations

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | varchar(36) | Conversation ID (UUID) | PK |
| user_id | varchar(50) | User ID | NOT NULL, INDEX |
| title | varchar(200) | Conversation title | DEFAULT '新对话' (New Chat) |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete | DEFAULT 0 |

**Indexes**: `idx_user_id` (user_id), `idx_update_time` (update_time)

---

### 29. AI Message Record Table ai_chat_messages

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| conversation_id | varchar(36) | Owning conversation ID | NOT NULL, INDEX |
| role | varchar(20) | Role: user / assistant | NOT NULL |
| content | text | Message content (Markdown) | NOT NULL |
| steps | json | Agent execution steps | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |

**Indexes**: `idx_conversation_id` (conversation_id)

---

### 30. AI Analysis History Table ai_analysis_history

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| user_id | varchar(50) | User ID | NOT NULL, DEFAULT 'default', INDEX |
| device_code | varchar(50) | Device code | |
| device_name | varchar(100) | Device name | |
| analysis_type | varchar(20) | Analysis type: spc / energy / capacity / llm | NOT NULL, INDEX |
| result_data | json | Analysis result data (full JSON) | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |

**Indexes**: `idx_user_id` (user_id), `idx_type` (analysis_type)

**Description**:
- Exclusive to mes-ai-service (belongs to the AI service domain along with the ai_chat_* tables)
- Isolated by `user_id`, filtered by `device_code` (each device only sees its own history)
- `DELETE /api/v1/agent/analysis/{id}` performs a physical delete (validates user_id)

---

### 31. Schema Migration Marker Table schema_migration_marker

One-time migration marker used by `V10_1`; a marker row is inserted for each migration that must only run once.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| migration | varchar(100) | Migration identifier (for example `V10_1`) | PK |
| applied_at | datetime | Applied time | DEFAULT CURRENT_TIMESTAMP |

**Description**: Created by `V10_1` / `V19` on the upgrade path and included in `sql/init.sql` (seeded with `V10_1` / `V20` / `V21` / `V22` / `V23` / `V24` / `V25` / `V26` / `V27` / `V28` / `V29`), so fresh installs contain the same 45 tables as upgraded databases.

---

### 32. Work Order Material Issue Table wo_material_issue

Stores cumulative material issue and return totals for each work order + material pair; added by `V20__work_order_material.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| work_order_id | bigint | Work order ID | NOT NULL |
| material_id | bigint | Material ID | NOT NULL |
| required_quantity | decimal(14,4) | BOM requirement quantity including scrap rate | NOT NULL, DEFAULT 0.0000 |
| issued_quantity | decimal(14,4) | Cumulative issued quantity | NOT NULL, DEFAULT 0.0000 |
| returned_quantity | decimal(14,4) | Cumulative returned quantity | NOT NULL, DEFAULT 0.0000 |
| unit | varchar(20) | Unit | DEFAULT '' |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_wo_material` (work_order_id, material_id), `idx_wo_material_material` (material_id)

**Description**:
- Net issued quantity = `issued_quantity - returned_quantity`; remaining requirement = `max(required_quantity - net issued, 0)`
- Issuing deducts available stock across inventory records (respecting locked stock), writes an `ISSUE` transaction with `reference_type = 'WORK_ORDER'` and `reference_id = work_order_id`
- Returning adds stock back and writes a `RETURN` transaction; completing a work order with a linked `product_id` posts `completed_quantity` finished goods into warehouse `主仓库` / batch `FINISHED` with a `RECEIVE` transaction (guarded by `wo_work_order.finished_stock_posted`)

---

### 33. Scoped API Token Table sys_api_token

Stores hashed API tokens for external integrations and service accounts; added by `V23__api_tokens.sql`. Plaintext tokens are shown only once on creation and are never stored.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| name | varchar(100) | Token display name | NOT NULL |
| token_prefix | varchar(24) | First 16 characters of the raw token for identification | NOT NULL |
| token_hash | char(64) | SHA-256 hex digest of the raw token | NOT NULL, UNIQUE |
| scopes | varchar(1000) | Comma-separated permission codes from `sys_permission` | NOT NULL |
| owner_user_id | bigint | Owner / creator user ID | NOT NULL |
| expires_at | datetime | Expiration time | NOT NULL |
| revoked_at | datetime | Revocation time; NULL means not revoked | |
| last_used_at | datetime | Last successful use time | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete flag | DEFAULT 0 |
| version | int | Optimistic lock version | DEFAULT 0 |
| deleted_time | datetime | Deletion time | |
| deleted_by | bigint | Deleting user ID | |

**Indexes**: `uk_api_token_hash` (token_hash), `idx_api_token_owner` (owner_user_id), `idx_api_token_expires` (expires_at)

**Description**:
- Raw token format is `mes_pat_<base64url(32 random bytes)>`; only the SHA-256 hash is persisted
- Scopes are validated against enabled `sys_permission` codes at creation; API tokens are limited to these scopes and cannot access role-only endpoints
- Java services validate the database row on every request (expiry, revocation, owner status, scopes); the gateway validates active metadata cached in Redis at `auth:api-token:<token_hash>`
- Revocation sets `revoked_at` and removes the Redis cache entry; see [API_TOKENS.md](API_TOKENS.md)

---

### 34. Audit Log Table sys_audit_log

Append-only structured audit trail for authentication, token lifecycle, admin actions, webhook configuration and AI write confirmations; added by `V24__audit_log.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| actor_user_id | bigint | Actor user ID (owner for API tokens) | |
| actor_name | varchar(100) | Actor display name or token name | |
| actor_type | varchar(20) | USER / API_TOKEN / SYSTEM / ANONYMOUS | NOT NULL, DEFAULT 'USER' |
| action | varchar(100) | Dot-separated action code | NOT NULL |
| resource_type | varchar(100) | Resource type | |
| resource_id | varchar(128) | Resource identifier | |
| result | varchar(20) | SUCCESS / FAILURE / DENIED / PENDING | NOT NULL, DEFAULT 'SUCCESS' |
| correlation_id | varchar(100) | Correlation / trace ID | |
| ip_address | varchar(64) | Client IP address | |
| detail | text | Sanitized JSON metadata (never secrets) | |
| create_time | datetime | Event time | DEFAULT CURRENT_TIMESTAMP |

**Indexes**: `idx_audit_action_time` (action, create_time), `idx_audit_actor` (actor_user_id, create_time), `idx_audit_resource` (resource_type, resource_id), `idx_audit_time` (create_time)

**Description**: Append-only through application APIs; retention defaults to 180 days (`mes.audit.retention-days`); see [AUDIT_LOG.md](AUDIT_LOG.md).

---

### 35. Transactional Outbox Table sys_outbox_event

Stores canonical event envelopes for reliable webhook fan-out; added by `V25__outbox_webhooks.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| event_id | varchar(64) | Event UUID | NOT NULL, UNIQUE |
| event_type | varchar(128) | Dot-separated event type | NOT NULL |
| aggregate_type | varchar(100) | Aggregate type | |
| aggregate_id | varchar(128) | Aggregate identifier | |
| correlation_id | varchar(100) | Correlation ID | |
| envelope | longtext | Canonical event envelope JSON | NOT NULL |
| status | varchar(20) | PENDING / PUBLISHED / FAILED | NOT NULL, DEFAULT 'PENDING' |
| retry_count | int | Dispatch retry count | NOT NULL, DEFAULT 0 |
| next_retry_at | datetime | Next dispatch time | |
| published_at | datetime | Fan-out completed time | |
| last_error | varchar(500) | Last dispatch error | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_outbox_event_id` (event_id), `idx_outbox_status_next` (status, next_retry_at), `idx_outbox_type` (event_type), `idx_outbox_create_time` (create_time)

---

### 36. Webhook Subscription Table sys_webhook_subscription

Stores active webhook endpoints, event filters and HMAC signing secrets; added by `V25__outbox_webhooks.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| name | varchar(100) | Subscription display name | NOT NULL |
| url | varchar(500) | Target HTTP(S) endpoint | NOT NULL |
| event_types | varchar(500) | Comma-separated event types or `*` | NOT NULL, DEFAULT '*' |
| secret | varchar(255) | HMAC signing secret (never returned by list API) | NOT NULL |
| active | tinyint | 1 active, 0 disabled | NOT NULL, DEFAULT 1 |
| description | varchar(255) | Description | |
| create_by | bigint | Creator user ID | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |
| deleted | int | Logical delete flag | NOT NULL, DEFAULT 0 |

**Indexes**: `idx_webhook_sub_active` (active, deleted)

---

### 37. Webhook Delivery Table sys_webhook_delivery

Stores per-subscription delivery attempts, HTTP results, retry schedule and dead-letter status; added by `V25__outbox_webhooks.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| subscription_id | bigint | Subscription ID | NOT NULL |
| outbox_event_id | bigint | Outbox event ID | |
| event_id | varchar(64) | Event UUID | NOT NULL |
| event_type | varchar(128) | Event type | NOT NULL |
| url | varchar(500) | Target URL snapshot | NOT NULL |
| request_body | longtext | Canonical envelope JSON sent | NOT NULL |
| status | varchar(20) | PENDING / SUCCESS / FAILED / DEAD | NOT NULL, DEFAULT 'PENDING' |
| attempt | int | Attempts made | NOT NULL, DEFAULT 0 |
| max_attempts | int | Maximum attempts before DEAD | NOT NULL, DEFAULT 5 |
| http_status | int | Last HTTP status code | |
| error_message | varchar(500) | Last error message | |
| next_retry_at | datetime | Next retry time | |
| last_attempt_at | datetime | Last attempt time | |
| delivered_at | datetime | Successful delivery time | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `idx_webhook_delivery_due` (status, next_retry_at), `idx_webhook_delivery_sub` (subscription_id, create_time), `idx_webhook_delivery_event` (event_id)

---

### 38. User Permission Override Table sys_user_permission

Per-user ALLOW / DENY permission overrides layered on top of role permissions; added by `V26__user_permissions.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| user_id | bigint | User ID | NOT NULL |
| permission_code | varchar(100) | Permission code from `sys_permission` | NOT NULL |
| effect | varchar(10) | ALLOW / DENY (DENY wins) | NOT NULL, DEFAULT 'ALLOW' |
| remark | varchar(255) | Reason or note | |
| create_by | bigint | Granted by user ID | |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_user_permission` (user_id, permission_code), `idx_user_permission_user` (user_id)

---

### 39. Predictive Maintenance Proposal Table ai_maintenance_proposal

Stores predictive maintenance findings and approval decisions; approving creates a maintenance work order; added by `V27__maintenance_proposals.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| device_code | varchar(64) | Device code | NOT NULL |
| device_name | varchar(128) | Device name | |
| title | varchar(200) | Proposal title | NOT NULL |
| description | text | Finding / reason | |
| severity | varchar(20) | LOW / MEDIUM / HIGH | NOT NULL, DEFAULT 'MEDIUM' |
| suggested_action | varchar(500) | Suggested maintenance action | |
| status | varchar(20) | PENDING / APPROVED / REJECTED | NOT NULL, DEFAULT 'PENDING' |
| work_order_id | bigint | Created maintenance work order ID | |
| create_by | bigint | Creator user ID | |
| decided_by | bigint | Approver / rejector user ID | |
| decided_at | datetime | Decision time | |
| decision_remark | varchar(500) | Decision remark | |
| deleted | int | Logical delete flag | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `idx_maint_proposal_status` (status, create_time), `idx_maint_proposal_device` (device_code), `idx_maint_proposal_wo` (work_order_id)

---

### 40. Twin Point Binding Table twin_point_binding

Maps PLC / telemetry point keys to 3D twin model instance properties (M5); added by `V28__twin_point_binding.sql`. The runtime dispatcher (`TwinPointDispatcher`, triggered by the `mes-device-data` Kafka consumer) compiles enabled rows into an in-memory snapshot and broadcasts mapped values over `/ws/dashboard` as `twin.point.update`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| device_id | varchar(64) | Device code (`dash_device_status.device_code`) or `*` for any device | NOT NULL |
| point_key | varchar(128) | Telemetry point key, e.g. `holding:40001`, `db:1:0`, `mqtt:speed`, `temperature` | NOT NULL |
| model_instance_id | varchar(128) | 3D twin model instance id (scenario station id) | NOT NULL |
| property | varchar(64) | Target model property: `state` / `runState` / `speed` / `temperature` / `utilization` ... | NOT NULL |
| value_type | varchar(16) | `number` / `boolean` / `string` / `enum` | NOT NULL, DEFAULT 'number' |
| mapping | json | Mapping spec: `scale`, `offset`, `enumMap`, `enumDefault`, `bitIndex`, `min`, `max`, `trueValue`, `falseValue` | |
| enabled | tinyint(1) | 1 enabled / 0 disabled (only enabled rows are loaded into the runtime snapshot) | NOT NULL, DEFAULT 1 |
| remark | varchar(255) | Remark | |
| deleted | int | Logical delete flag (kept 0; CRUD uses physical delete) | DEFAULT 0 |
| create_time | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| update_time | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_twin_binding_point` (device_id, point_key, model_instance_id, property), `idx_twin_binding_device` (device_id, enabled), `idx_twin_binding_model` (model_instance_id), `idx_twin_binding_property` (property)

**Description**: Application-level validation mirrors the columns (device id / point key / model instance / property patterns, mapping keys and ranges). CRUD invalidates the runtime snapshot revision so the next Kafka telemetry record reloads enabled bindings.

---

### 41. Parameter Dispatch Batch Table dispatch_batch

One parameter dispatch batch derived from a Scenario v1 document (M6): lifecycle status (`DRAFT` / `DRY_RUN` / `APPROVED` / `DISPATCHING` / `COMPLETED` / `FAILED` / `ROLLED_BACK`), approver and append-only event log; added by `V29__dispatch_exceptions.sql` and folded into `sql/init.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| scenario_id | varchar(128) | Source scenario id | |
| scenario_json | longtext | Scenario v1 document snapshot used for command generation | |
| snapshot_id | varchar(128) | Optional simulation snapshot id | |
| version | int | Batch version (increments per scenario) | NOT NULL, DEFAULT 1 |
| status | varchar(20) | `DRAFT` / `DRY_RUN` / `APPROVED` / `DISPATCHING` / `COMPLETED` / `FAILED` / `ROLLED_BACK` | NOT NULL, DEFAULT 'DRAFT' |
| created_by | varchar(100) | Creator | |
| approved_by | varchar(100) | Approver (`X-Approved-By` or authenticated user) | |
| note | varchar(500) | Free-form note | |
| events_json | longtext | Append-only JSON array of transition / audit events | |
| created_at | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `idx_dispatch_batch_status` (status, created_at), `idx_dispatch_batch_scenario` (scenario_id)

---

### 42. Parameter Dispatch Command Table dispatch_command

One writable device point per row belonging to a dispatch batch; tracks send / ack / read-back / error state and is the unit of rollback (M6); added by `V29__dispatch_exceptions.sql` and folded into `sql/init.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| batch_id | bigint | Owning `dispatch_batch.id` | NOT NULL |
| device_id | varchar(64) | Target device id | NOT NULL |
| address | varchar(64) | Device point address (e.g. `holding:40001`) | NOT NULL |
| data_type | varchar(20) | `UInt16` / `Int16` / `UInt32` / `Int32` / `Float32` / `Boolean` | NOT NULL, DEFAULT 'UInt16' |
| value_text | varchar(100) | Resolved target value (text) | NOT NULL |
| previous_value_text | varchar(100) | Value before dispatch (used for rollback; NULL = type default) | |
| status | varchar(20) | `PENDING` / `SENT` / `ACKED` / `FAILED` / `ROLLED_BACK` | NOT NULL, DEFAULT 'PENDING' |
| idempotency_key | varchar(160) | Unique idempotency key sent to the device gateway (`dsp-<batchId>-<seq>`, `-rb` suffix for rollback) | NOT NULL, UNIQUE |
| sent_at | datetime | Time sent to the device gateway | |
| acked_at | datetime | Time acknowledged by the device gateway | |
| readback_value | varchar(100) | Value read back from the device after write | |
| error_message | varchar(500) | Gateway / device error message | |
| created_at | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_dispatch_command_idem` (idempotency_key), `idx_dispatch_command_batch` (batch_id, id), `idx_dispatch_command_device` (device_id, address)

---

### 43. Dispatch Whitelist Table dispatch_whitelist

Writable-point allow-list enforced when creating and dry-running dispatch batches (M6); added by `V29__dispatch_exceptions.sql` and folded into `sql/init.sql`. Demo seeds: enabled `holding:*` / `coil:*` rows for `line-mes-01`, `PLC-01` (`holding:*`, `coil:*`, `holding:400*` UInt16) and `holding:*` rows for the shipped reference scenario ids `scn_inspection_line` and `scn_machining_cell`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| device_id | varchar(64) | Device id the rule applies to | NOT NULL |
| address_pattern | varchar(100) | Exact address or prefix pattern ending with `*` (e.g. `holding:40001`, `holding:400*`, `holding:*`) | NOT NULL |
| data_type | varchar(20) | Allowed data type, `*` = any | NOT NULL, DEFAULT '*' |
| enabled | tinyint(1) | 1 = enabled, 0 = disabled | NOT NULL, DEFAULT 1 |
| remark | varchar(255) | Remark | |
| created_at | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `uk_dispatch_whitelist_device_pattern` (device_id, address_pattern)

---

### 44. Exception Grading Rule Table exception_rule

Priority-ordered exception grading rules (M6): a flat predicate DSL condition is matched against facts and mapped to a level `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` with action flags; added by `V29__dispatch_exceptions.sql` and folded into `sql/init.sql`. Four demo rules are seeded (ids 1–4: critical device alarm auto-resolve, device fault degrade, quality defect rate degrade, order delay manual).

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| name | varchar(200) | Rule name | NOT NULL |
| priority | int | Higher value = higher priority (ties broken by lower id) | NOT NULL, DEFAULT 100 |
| enabled | tinyint(1) | 1 = enabled, 0 = disabled | NOT NULL, DEFAULT 1 |
| condition_json | text | Predicate DSL condition (JSON object) | NOT NULL |
| level | varchar(20) | `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` | NOT NULL, DEFAULT 'MANUAL' |
| action_config | text | Action flags JSON, e.g. `{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}` | |
| created_at | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `idx_exception_rule_enabled_priority` (enabled, priority)

---

### 45. Exception Case Table exception_case

One evaluated exception case (M6): source, facts, matched rule, graded level / executed action, status, AI suggestion and handling info; added by `V29__dispatch_exceptions.sql` and folded into `sql/init.sql`.

| Field | Type | Description | Constraints |
|-----|------|------|------|
| id | bigint | Primary key ID | PK, AUTO_INCREMENT |
| source_type | varchar(20) | `ALARM` / `QUALITY` / `DEVICE` / `MANUAL` | NOT NULL |
| source_id | varchar(128) | Source entity id (alarm id, work order id, ...) | |
| device_id | varchar(64) | Related device id | |
| title | varchar(255) | Case title | NOT NULL |
| detail | varchar(1000) | Case detail | |
| facts_json | text | Facts used for rule evaluation (JSON object) | |
| rule_id | bigint | Matched `exception_rule.id` (NULL = default fallback MANUAL) | |
| level | varchar(20) | `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` | NOT NULL |
| action | varchar(20) | Executed action (`AUTO_RESOLVE` / `DEGRADE` / `MANUAL`) | NOT NULL |
| status | varchar(20) | `OPEN` / `AUTO_RESOLVED` / `DEGRADED` / `ESCALATED` / `RESOLVED` | NOT NULL, DEFAULT 'OPEN' |
| ai_suggestion | text | AI / rule-based handling suggestion | |
| handled_by | varchar(100) | Handler (`system` or user) | |
| handled_at | datetime | Handled time | |
| created_at | datetime | Creation time | DEFAULT CURRENT_TIMESTAMP |
| updated_at | datetime | Update time | ON UPDATE CURRENT_TIMESTAMP |

**Indexes**: `idx_exception_case_status` (status, created_at), `idx_exception_case_level` (level), `idx_exception_case_device` (device_id)

---

## Table Relationship Diagram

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

## Index Summary

| Table | Index Name | Columns |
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

## Current Database State

### Table Record Count Statistics

Fresh `sql/init.sql` import (45 tables):

| Table | Record Count |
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

### Connection Information

- **Host**: localhost:3306 (Docker: mes-mysql:3306)
- **Database**: mes_db
- **User**: root
- **Password**: Injected via `.env` / environment variables `MYSQL_ROOT_PASSWORD` / `MYSQL_PASSWORD` (no default value)

### Common Queries

```sql
-- View all tables
SHOW TABLES;

-- View quality inspection records
SELECT id, sn, check_type, check_result FROM qms_quality_record LIMIT 10;

-- View work orders
SELECT id, order_no, product_name, status FROM wo_work_order LIMIT 10;

-- View process templates
SELECT id, template_name, template_code, status FROM proc_template;
```

---

## Demo Seed Data

`sql/init.sql` ships ready-to-run demo data, including 5 users (`admin / admin123`), 30 permission codes, 71 role-permission assignments for the 5 built-in roles, 8 work orders, 12 work reports, 6 process templates, 10 process parameters, 17 process steps, 4 workstations / 2 production lines, 1 BOM with 5 items, 11 materials, 11 inventory rows, 8 inventory transactions, 12 device status rows, 15 OEE rows, 14 production stats rows, 10 quality inspection records, 4 traceability records, 60 calendar days, 2 shifts, 7 dispatch whitelist rows (demo devices plus the shipped reference scenario ids) and 4 exception grading rules. `wo_material_issue`, `sys_api_token`, `sys_audit_log`, `sys_outbox_event`, `sys_webhook_subscription`, `sys_webhook_delivery`, `sys_user_permission`, `ai_maintenance_proposal`, `twin_point_binding`, `dispatch_batch`, `dispatch_command` and `exception_case` start empty; no API tokens or webhook subscriptions are seeded. Work orders can be linked to a product material and BOM on creation or while still in `CREATED` status. Use the common queries above or inspect `sql/init.sql` for exact rows.

---

## Version History

> **Execution method**: For a fresh database, first execute `sql/init.sql` (full latest schema + seed data); for upgrading an existing database, execute `V*.sql` in ascending version order (`V2 ~ V29`).
> **Idempotency**: V2/V4/V5.5/V9/V14/V16/V17/V18/V20/V21 use stored procedures or existence checks (skip if the column/index already exists); V6/V7/V8 use `CREATE TABLE IF NOT EXISTS` / deduplicated inserts; V19 adds `bom_item.update_time` conditionally, normalizes legacy material types and aligns status/comments; V20 conditionally adds work-order product/BOM linkage columns and indexes and creates `wo_material_issue`; V21 conditionally adds `sys_user.token_version` and seeds `basic:view` / `inventory:view` permissions with role assignments; V22 conditionally adds `dash_device_status.protocol`; V23 uses `CREATE TABLE IF NOT EXISTS` for `sys_api_token` + `INSERT IGNORE` marker; V24/V25/V26/V27/V28/V29 create `sys_audit_log`, the outbox/webhook tables, `sys_user_permission`, `ai_maintenance_proposal`, `twin_point_binding`, `dispatch_batch`, `dispatch_command`, `dispatch_whitelist`, `exception_rule` and `exception_case` with `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` markers and seeds; **all scripts can be safely executed repeatedly**.
> **Note**: V9 removed the destructive statement that "uniformly resets all user passwords to admin123"; the `wo_work_report.audit_*` columns added in V18 treat legacy reports as `APPROVED` by default. V19 standardizes `material_type` codes (`RAW/SEMI/FINISHED/SUPPLY`), adds `bom_item.update_time`, and aligns status comments with the backend validation rules. V20 links work orders to product materials and BOMs and adds `wo_material_issue` plus the finished-goods posting flag. V21 adds `sys_user.token_version` for immediate token revocation and the `basic:view` / `inventory:view` read permissions. V22 adds `dash_device_status.protocol`; V23 adds `sys_api_token` for scoped integration tokens. V24 adds `sys_audit_log`; V25 adds outbox and webhook tables; V26 adds per-user permission overrides; V27 adds predictive maintenance proposals; V28 adds `twin_point_binding` for PLC/telemetry point → 3D twin model property bindings; V29 adds parameter dispatch (`dispatch_batch`, `dispatch_command`, `dispatch_whitelist` with demo seeds) and exception grading (`exception_rule` with four demo rules, `exception_case`).

| Version | Date | Description |
|-----|------|------|
| V1 | Initial creation | Base table structure |
| V2 | 2026-04-06 | Add deleted_time, deleted_by columns (idempotent) |
| V3 | 2026-04-10 | Improve quality management table structure and sample data |
| V3.1 | 2026-04-10 | Fix Chinese garbled characters, add test data |
| V4 | 2026-04-13 | Permission enhancements (sys_role, sys_permission, sys_menu, sys_role_permission) (idempotent) |
| V5 | 2026-05-02 | Alarm event table (`dash_alarm_event`) |
| V5.5 | 2026-07-27 | Fix composite unique constraint indexes (uk_username etc. upgraded to (column, deleted); correct the column names proc_parameter.param_name / wo_work_report.report_time, idempotent) |
| V6 | 2026-07-28 | BOM/material/inventory tables, test data (inventory seed fixes batch_no='INIT-BATCH' to guarantee unique-key deduplication; transaction records use NOT EXISTS to prevent duplicates) |
| V7 | 2026-07-28 | AI conversation history (ai_chat_conversations + ai_chat_messages, CREATE IF NOT EXISTS, no longer DROP) |
| V8 | 2026-08-02 | AI analysis history (ai_analysis_history, same as above) |
| V9 | 2026-08-02 | Schema completion: sys_user (nickname/avatar/employee_no/department/position/manager_id/hire_date/role_id), sys_permission(icon), sys_role_permission(sort), uk_username→(username,deleted), init.sql improvements (idempotent; removed "uniformly reset passwords to admin123") |
| V10 | 2026-08-12 | Scheduling board: wo_work_order adds sort_order (scheduling order within device) (idempotent) |
| V10.1 | 2026-08-12 | Scheduling demo data: add planned times to machining-type work orders |
| V11 | 2026-08-13 | APS scheduling: mes_shift shifts / mes_work_calendar work calendar / wo_schedule step-level scheduling details / wo_schedule_log change log / mes_workstation capacity+bottleneck columns / proc_step process step seeds (idempotent: tables IF NOT EXISTS, conditional column addition, seeds deduplicated by template_id+step_no) / work order associated process template |
| V12 | 2026-08-13 | Scheduling board permissions: menu (planning) + permission codes (planning:view / planning:edit) + role assignments |
| V13 | 2026-08-14 | Complete sys_permission permission codes (workorder:view etc., 19 entries, aligned with init.sql) + reassign permissions to 5 roles; fixes the issue where menus/buttons were hidden on old databases due to missing permission codes |
| V14 | 2026-08-17 | Add the `device_type` column to `dash_device_status` (idempotent) |
| V15 | 2026-12-18 | Fix `qms_quality_record` / `qms_traceability` schema drift caused by older V3 and complete unique keys (idempotent) |
| V16 | 2026-12-18 | Dedicated `sys_user.settings` column; personal settings no longer reuse `avatar` (idempotent) |
| V17 | 2026-12-18 | Fix the `dash_alarm_event.level` column missed by older V5 table creation (idempotent) |
| V18 | 2026-12-18 | Add report audit columns `audit_status` / `audit_remark` / `audit_by` / `audit_time` to `wo_work_report`; legacy reports default to `APPROVED` (idempotent) |
| V19 | 2026-12-20 | Add `bom_item.update_time`; normalize legacy Chinese `material_type` values to `RAW/SEMI/FINISHED/SUPPLY`; align `bom` / `mes_production_line` / `mes_workstation` status and `inventory_transaction.reference_type` comments; ensure `schema_migration_marker` exists on the upgrade path (idempotent) |
| V20 | 2026-12-21 | Add `wo_work_order.product_id` / `bom_id` / `finished_stock_posted` with indexes; create `wo_material_issue` for material issue / return totals (idempotent) |
| V21 | 2026-12-22 | Add `sys_user.token_version` for immediate token revocation; add `basic:view` / `inventory:view` read permissions and built-in role assignments (idempotent) |
| V22 | 2026-12-22 | Add `dash_device_status.protocol` for the device connectivity source (MQTT / MODBUS_TCP / OPC_UA / SECS_GEM / HTTP / custom; idempotent) |
| V23 | 2026-12-23 | Create `sys_api_token` for scoped API tokens (hashed secret, prefix, scopes, expiry, revocation, last-used tracking; idempotent) |
| V24 | 2026-12-23 | Create `sys_audit_log` append-only audit log with action/actor/resource/time indexes (idempotent) |
| V25 | 2026-12-23 | Create `sys_outbox_event`, `sys_webhook_subscription` and `sys_webhook_delivery` for signed webhook delivery (idempotent) |
| V26 | 2026-12-24 | Create `sys_user_permission` for per-user ALLOW / DENY permission overrides (idempotent) |
| V27 | 2026-12-24 | Create `ai_maintenance_proposal` for predictive maintenance approval workflow (idempotent) |
| V28 | 2026-12-25 | Create `twin_point_binding` for PLC / telemetry point → 3D twin model property bindings with mapping spec (M5, idempotent) |
| V29 | 2026-12-25 | Create `dispatch_batch`, `dispatch_command`, `dispatch_whitelist`, `exception_rule` and `exception_case`; seed demo whitelist rows (demo devices + shipped reference scenario ids) and 4 demo exception rules via `INSERT IGNORE` (M6, idempotent; folded into `sql/init.sql`) |

---

*Last updated: 2026-12-25*
