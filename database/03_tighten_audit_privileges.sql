 -- =====================================================================
-- 03_tighten_audit_privileges.sql
-- 用途：在 V1 建表完成后执行——审计表写权限收紧 + 只读审计账号授权
-- 执行者：root
-- 实际执行记录：2026-10-29 已按本方案执行并验证通过
-- 方案说明：MySQL 不支持"库级 GRANT → 表级 REVOKE"，故采用反向授权：
--   库级仅 SELECT/INSERT（见 00），UPDATE/DELETE 按业务表逐表授予，
--   审计表 ai_audit_log / web_operation_log 不在授予清单中。
-- =====================================================================

-- 1. 防御性复核：确保库级无 UPDATE/DELETE（partial_revokes=ON 时合法）
REVOKE UPDATE, DELETE ON `smart_tutor`.* FROM 'app_smart_tutor'@'localhost';

-- 2. 业务表逐表授予 UPDATE/DELETE（21 张，排除两张审计表）
--    以下语句由 information_schema 动态生成，与新表加入时需同步补充
GRANT UPDATE, DELETE ON smart_tutor.user TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.school_class TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.class_member TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.knowledge TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.knowledge_prerequisite TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.question TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.question_knowledge TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.paper TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.paper_question TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.assignment TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.assignment_question TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.submission TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.answer_record TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.answer_error_tag TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.error_tag TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.chat_session TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.chat_message TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.microcourse TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.microcourse_task TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.file_record TO 'app_smart_tutor'@'localhost';
GRANT UPDATE, DELETE ON smart_tutor.question_import_task TO 'app_smart_tutor'@'localhost';

-- 3. 只读审计账号：仅可查两张审计表
GRANT SELECT ON smart_tutor.ai_audit_log TO 'audit_reader'@'localhost';
GRANT SELECT ON smart_tutor.web_operation_log TO 'audit_reader'@'localhost';

FLUSH PRIVILEGES;

-- ---------------------------------------------------------------------
-- 附录：动态生成第 2 节语句的查询（新增业务表时重新生成核对）
-- SELECT CONCAT('GRANT UPDATE, DELETE ON smart_tutor.', table_name,
--   ' TO ''app_smart_tutor''@''localhost'';')
-- FROM information_schema.tables
-- WHERE table_schema='smart_tutor'
--   AND table_name NOT IN ('ai_audit_log','web_operation_log');
-- =====================================================================
