-- =====================================================================
-- V5__question_visibility_and_microcourse_status.sql
-- 用途：题库私有/公开可见性；微课软删除标记
-- 变更：question 增加 visibility（存量默认 PRIVATE）
--       microcourse 增加 status（存量默认 ACTIVE）
-- =====================================================================

ALTER TABLE `question`
  ADD COLUMN `visibility` VARCHAR(16) NOT NULL DEFAULT 'PRIVATE'
    COMMENT 'PRIVATE/PUBLIC' AFTER `created_by`,
  ADD KEY `idx_question_visibility` (`visibility`, `subject`, `status`);

ALTER TABLE `microcourse`
  ADD COLUMN `status` VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
    COMMENT 'ACTIVE/DELETED' AFTER `version`,
  ADD KEY `idx_micro_status` (`status`, `visibility`);
