-- =====================================================================
-- V2.11 「AI 出题」异步逐题任务
-- 原 /questions/ai-generate/preview 为一次性同步返回，无法展示逐题进度。
-- 新增任务表与题目项表：后端逐题真实调用模型，每完成一题即落库状态，
-- 前端轮询即可看到「待生成 → 生成中 → 已完成/失败」的真实逐题进度；
-- 关闭面板或刷新页面不影响任务执行，重新打开可恢复进度与结果。
-- 旧的同步预览接口保留兼容。
-- =====================================================================

CREATE TABLE `ai_generate_task` (
    `id`                 BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `teacher_id`         BIGINT       NOT NULL COMMENT '触发教师',
    `source_question_id` BIGINT       NULL COMMENT '题库母题 ID（NULL=手动输入母题）',
    `model_id`           BIGINT       NULL COMMENT '使用的模型 ID（NULL=变式场景默认）',
    `status`             VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/RUNNING/PARTIAL/COMPLETED/FAILED',
    `total_items`        INT          NOT NULL DEFAULT 0,
    `done_items`         INT          NOT NULL DEFAULT 0 COMMENT '已出结果题数（DONE+FAILED）',
    `request_json`       TEXT         NOT NULL COMMENT '出题请求快照（母题/数量/难度/知识点）',
    `warnings_json`      TEXT         NULL COMMENT '校验类提示（不含逐题失败原因）',
    `demo_mode`          TINYINT      NOT NULL DEFAULT 0 COMMENT '是否演示模式输出',
    `error_msg`          VARCHAR(500) NULL COMMENT '任务整体失败原因',
    `created_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY `idx_agt_teacher` (`teacher_id`),
    KEY `idx_agt_status` (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci
  COMMENT = 'AI 出题异步任务（逐题进度真实落库）';

CREATE TABLE `ai_generate_task_item` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `task_id`       BIGINT       NOT NULL,
    `seq`           INT          NOT NULL COMMENT '第几题（1 基）',
    `status`        VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/DONE/FAILED',
    `subject`       VARCHAR(20)  NULL,
    `question_type` VARCHAR(30)  NULL,
    `draft_json`    TEXT         NULL COMMENT '该题生成结果（AiQuestionDraft JSON，未入库）',
    `error_message` VARCHAR(500) NULL COMMENT '失败原因',
    `started_at`    DATETIME     NULL COMMENT '开始调用模型时间',
    `finished_at`   DATETIME     NULL COMMENT '出结果时间',
    KEY `idx_agti_task` (`task_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci
  COMMENT = 'AI 出题任务题目项（逐题状态）';
