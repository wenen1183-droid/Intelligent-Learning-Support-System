-- V11：把数据安全 / 模型安全 / 应用安全检查接入 AI 业务流程
-- 1. ai_security_check：按业务任务记录真实检查节点（无随机数据，全部来自后端实际执行结果）
-- 2. 任务项补充失败原因码与安全事件编号，供前端弹窗去重与定位
-- 3. 知识图解记录确认方案版本，生成/重试时核对

CREATE TABLE IF NOT EXISTS `ai_security_check` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT,
  `scene`        VARCHAR(30)  NOT NULL COMMENT 'QUESTION_GEN / GRADE / KG_PLAN / KG_IMAGE / CHAT',
  `subject_type` VARCHAR(30)  NOT NULL COMMENT 'AI_GENERATE_TASK / GRADE_TASK / KG_TASK / CHAT_SESSION / PREVIEW',
  `subject_id`   BIGINT       NOT NULL,
  `item_seq`     INT          NOT NULL DEFAULT 0 COMMENT '任务内序号，0 表示任务级检查',
  `node_code`    VARCHAR(60)  NOT NULL,
  `node_name`    VARCHAR(80)  NOT NULL,
  `status`       VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PASS/MASKED/BLOCKED/REVIEW/FAILED/SKIPPED',
  `rule_code`    VARCHAR(60)  NULL,
  `summary`      VARCHAR(300) NULL,
  `event_id`     BIGINT       NULL COMMENT '关联 security_event 编号',
  `actor_id`     BIGINT       NULL,
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_asc_node` (`scene`, `subject_type`, `subject_id`, `item_seq`, `node_code`),
  KEY `idx_asc_subject` (`subject_type`, `subject_id`),
  KEY `idx_asc_actor` (`actor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 业务安全检查节点轨迹';

ALTER TABLE `ai_generate_task_item`
  ADD COLUMN `error_code` VARCHAR(40) NULL COMMENT '失败原因码：AI_INPUT_BLOCKED / AI_OUTPUT_INVALID / AI_UNAVAILABLE 等' AFTER `error_message`,
  ADD COLUMN `security_event_id` BIGINT NULL COMMENT '关联安全事件编号' AFTER `error_code`;

ALTER TABLE `grade_task_item`
  ADD COLUMN `error_code` VARCHAR(40) NULL COMMENT '失败原因码：AI_INPUT_BLOCKED / AI_OUTPUT_INVALID / AI_UNAVAILABLE 等' AFTER `error_message`,
  ADD COLUMN `security_event_id` BIGINT NULL COMMENT '关联安全事件编号' AFTER `error_code`;

ALTER TABLE `knowledge_graph_task`
  ADD COLUMN `confirmed_plan_version` INT NULL COMMENT '教师确认方案时的方案版本号' AFTER `plan_confirmed_at`;

ALTER TABLE `knowledge_graph_image`
  ADD COLUMN `plan_version` INT NULL COMMENT '图片提示词所属方案版本' AFTER `prompt`,
  ADD COLUMN `security_event_id` BIGINT NULL COMMENT '关联安全事件编号' AFTER `error_msg`;
