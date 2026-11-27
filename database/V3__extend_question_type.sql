-- =====================================================================
-- V3__extend_question_type.sql
-- 用途：题型扩展，对齐《需求规格说明书》4.4.1（docx 解析识别题型）与 4.6（答题页题型）
-- 变更：question.question_type 由 VARCHAR(20) 扩展为 VARCHAR(32)
--       原 VARCHAR(20) 放不下 READING_COMPREHENSION（21 字符）
-- 题型全集（7 类）：
--   SINGLE_CHOICE         单选题
--   MULTIPLE_CHOICE       多选题
--   TRUE_FALSE            判断题
--   FILL_BLANK            填空题
--   SHORT_ANSWER          简答题
--   READING_COMPREHENSION 阅读理解
--   TRANSLATION           翻译题
-- 影响：仅放宽长度，不改变已有数据语义；执行时表内暂无历史数据
-- =====================================================================

ALTER TABLE `question`
  MODIFY COLUMN `question_type` VARCHAR(32) NOT NULL
  COMMENT 'SINGLE_CHOICE/MULTIPLE_CHOICE/TRUE_FALSE/FILL_BLANK/SHORT_ANSWER/READING_COMPREHENSION/TRANSLATION';
