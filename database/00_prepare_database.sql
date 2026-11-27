-- =====================================================================
-- 00_prepare_database.sql  【待审查 · 暂不执行】
-- 用途：创建项目数据库 + 最小权限应用账号 + 只读审计账号
-- 执行者：root（或具有 CREATE USER/GRANT 权限的管理员）
-- 执行方式：见 docs 中的执行计划；密码交互式输入，不写入任何文件
-- 依据：P0-A《02 数据字典与关系说明》第 3/4 节（服务账号权限矩阵）
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. 数据库（名称待你确认，默认建议 smart_tutor；如修改请同步改 GRANT）
-- ---------------------------------------------------------------------
CREATE DATABASE IF NOT EXISTS `smart_tutor`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_general_ci;

-- ---------------------------------------------------------------------
-- 2. 应用账号（后端服务使用）
--    密码占位：<APP_PASSWORD>，执行时由你交互式决定，不入库到 Git
--    权限设计（最小权限）：
--      - 业务表：SELECT/INSERT/UPDATE/DELETE（DELETE 实际仅用于清理 TEMP 文件记录）
--      - 审计表 ai_audit_log / web_operation_log：仅 SELECT/INSERT，禁止 UPDATE/DELETE
-- ---------------------------------------------------------------------
CREATE USER IF NOT EXISTS 'app_smart_tutor'@'localhost' IDENTIFIED BY '<APP_PASSWORD>';

-- 库级仅授予 SELECT/INSERT（不含 UPDATE/DELETE）；
-- 业务表的 UPDATE/DELETE 与审计表的权限收紧由 03_tighten_audit_privileges.sql
-- 在建表完成后执行（MySQL 不支持"库级授予→表级撤销"）
GRANT SELECT, INSERT ON `smart_tutor`.* TO 'app_smart_tutor'@'localhost';

-- ---------------------------------------------------------------------
-- 3. 只读审计账号（管理员在 Workbench 中查询审计日志用，可选）
--    只允许读两张审计表 + 必要的关联表（user/school_class 元数据脱敏用）
-- ---------------------------------------------------------------------
CREATE USER IF NOT EXISTS 'audit_reader'@'localhost' IDENTIFIED BY '<AUDIT_PASSWORD>';

-- audit_reader 的表级 SELECT 授权在 03 中执行（表需先存在）

FLUSH PRIVILEGES;

-- ---------------------------------------------------------------------
-- 验证语句（执行后人工核对，输出应体现上述权限边界）
-- ---------------------------------------------------------------------
-- SHOW GRANTS FOR 'app_smart_tutor'@'localhost';
-- SHOW GRANTS FOR 'audit_reader'@'localhost';
-- SELECT DEFAULT_CHARACTER_SET_NAME, DEFAULT_COLLATION_NAME
--   FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = 'smart_tutor';
