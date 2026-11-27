-- =====================================================================
-- V4__fix_answer_record_unique.sql
-- 用途：answer_record 增加 (submission_id, question_id) 唯一键，防止重复作答产生多行
-- 变更：先清理历史上同一次提交同一题的重复记录（保留 id 最大的一条），
--       再删除其关联错因标签，最后添加唯一键
-- 影响：幂等性由 Flyway 版本表保证；不含业务数据语义变更
-- =====================================================================

CREATE TEMPORARY TABLE dup_answer AS
SELECT a1.id AS id
FROM answer_record a1
JOIN answer_record a2
  ON a1.submission_id = a2.submission_id
 AND a1.question_id = a2.question_id
 AND a1.id > a2.id;

DELETE aet FROM answer_error_tag aet JOIN dup_answer d ON d.id = aet.answer_id;
DELETE ar  FROM answer_record ar  JOIN dup_answer d ON d.id = ar.id;
DROP TEMPORARY TABLE dup_answer;

ALTER TABLE answer_record
  ADD UNIQUE KEY uk_answer_submission_question (submission_id, question_id);
