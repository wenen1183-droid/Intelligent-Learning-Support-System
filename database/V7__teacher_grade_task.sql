-- =====================================================================
-- V2.11 教师端 AI 批改增强
-- 1) 作业级「主观题批改方式」：MANUAL / ON_DEMAND / AUTO
--    历史作业保持 AUTO（提交后自动 AI 批改），新作业默认 ON_DEMAND。
-- 2) 教师触发的 AI 批改任务表：任务与题目项分离，支持进度查询、
--    失败重试、关闭面板后恢复、结果确认采用（不直接覆盖成绩）。
-- =====================================================================

ALTER TABLE `assignment`
    ADD COLUMN `subjective_grade_mode` VARCHAR(20) NOT NULL DEFAULT 'AUTO'
    COMMENT '主观题批改方式：MANUAL=教师手动 / ON_DEMAND=教师选择题目后触发AI / AUTO=提交后自动AI（历史作业默认）'
    AFTER `allow_late`;

CREATE TABLE `grade_task` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `submission_id` BIGINT       NOT NULL COMMENT '提交 ID（绑定具体作答次数）',
    `assignment_id` BIGINT       NOT NULL,
    `teacher_id`     BIGINT       NOT NULL COMMENT '触发教师',
    `model_id`      BIGINT       NULL COMMENT '使用的模型 ID（NULL=GRADE 场景默认）',
    `status`        VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/RUNNING/PARTIAL/COMPLETED/FAILED/APPLIED',
    `total_items`   INT          NOT NULL DEFAULT 0,
    `done_items`    INT          NOT NULL DEFAULT 0 COMMENT '已出结果题数（DONE+FAILED+SKIPPED）',
    `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY `idx_gt_submission` (`submission_id`),
    KEY `idx_gt_status` (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci
  COMMENT = '教师触发的 AI 批改任务';

CREATE TABLE `grade_task_item` (
    `id`               BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `task_id`          BIGINT        NOT NULL,
    `answer_record_id` BIGINT        NOT NULL,
    `question_id`      BIGINT        NOT NULL,
    `seq`              INT           NOT NULL COMMENT '题目在作业中的序号',
    `status`           VARCHAR(20)   NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/RUNNING/DONE/FAILED/SKIPPED',
    `score`            DECIMAL(6, 2) NULL COMMENT 'AI 批改得分（任务结果，待教师采用）',
    `confidence`       DECIMAL(4, 3) NULL,
    `analysis`         TEXT          NULL COMMENT 'AI 点评（含扣分原因/错因/建议）',
    `error_tags_json`  TEXT          NULL,
    `error_message`    VARCHAR(500)  NULL COMMENT '失败/跳过原因',
    `graded_at`        DATETIME      NULL,
    KEY `idx_gti_task` (`task_id`),
    KEY `idx_gti_record` (`answer_record_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci
  COMMENT = 'AI 批改任务题目项';
