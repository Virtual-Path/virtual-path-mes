USE mes_db;

-- =====================================================
-- Virtual Path MES - V21 security hardening
-- 1) sys_user.token_version: invalidate all existing tokens on password
--    change / admin reset / role or status change
-- 2) Explicit read permissions for base data and inventory endpoints
-- 3) Assign new read permissions to built-in roles
-- Idempotent: safe to run repeatedly on MySQL 8.0.33.
-- =====================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `schema_migration_marker` (
    `migration` varchar(100) NOT NULL,
    `applied_at` datetime DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`migration`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库迁移标记表';

DROP PROCEDURE IF EXISTS mes_v21_add_column_if_missing;

DELIMITER //
CREATE PROCEDURE mes_v21_add_column_if_missing(
    IN tbl_name  VARCHAR(64),
    IN col_name   VARCHAR(64),
    IN col_def    VARCHAR(512)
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

CALL mes_v21_add_column_if_missing(
    'sys_user',
    'token_version',
    'int NOT NULL DEFAULT ''0'' COMMENT ''Token版本号(改密/禁用后递增使旧Token失效)'' AFTER `role_id`'
);

DROP PROCEDURE IF EXISTS mes_v21_add_column_if_missing;

-- 1) Permission codes (permission_code is unique; INSERT IGNORE is idempotent)
INSERT IGNORE INTO `sys_permission` (`permission_name`, `permission_code`, `permission_type`, `parent_id`, `path`, `sort`) VALUES
('基础数据查看', 'basic:view', 'BUTTON', 0, '', 12),
('库存查看', 'inventory:view', 'BUTTON', 0, '', 13);

-- 2) Role assignments (no unique constraint on older databases; use NOT EXISTS)
-- ADMIN: all permissions
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id
FROM `sys_role` r
JOIN `sys_permission` p ON p.permission_code IN ('basic:view', 'inventory:view')
WHERE r.role_code = 'ADMIN' AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `sys_role_permission` rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- MANAGER: base data + inventory read
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id
FROM `sys_role` r
JOIN `sys_permission` p ON p.permission_code IN ('basic:view', 'inventory:view')
WHERE r.role_code = 'MANAGER' AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `sys_role_permission` rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- USER: base data read only (no inventory)
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id
FROM `sys_role` r
JOIN `sys_permission` p ON p.permission_code = 'basic:view'
WHERE r.role_code = 'USER' AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `sys_role_permission` rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- QC: base data read only
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id
FROM `sys_role` r
JOIN `sys_permission` p ON p.permission_code = 'basic:view'
WHERE r.role_code = 'QC' AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `sys_role_permission` rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- ENGINEER: base data + inventory read
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT r.id, p.id
FROM `sys_role` r
JOIN `sys_permission` p ON p.permission_code IN ('basic:view', 'inventory:view')
WHERE r.role_code = 'ENGINEER' AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM `sys_role_permission` rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

INSERT IGNORE INTO `schema_migration_marker` (`migration`) VALUES ('V21');

-- Normalize AUTO_INCREMENT floors so fresh install and upgrade paths produce identical table options
ALTER TABLE `sys_permission` AUTO_INCREMENT = 100000;
ALTER TABLE `sys_role_permission` AUTO_INCREMENT = 100000;
