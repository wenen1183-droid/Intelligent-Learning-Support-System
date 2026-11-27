-- =====================================================================
-- V2.11 安全中心：真实安全事件（数据安全 / 模型安全 / 应用安全）
-- 仅记录系统真实发生的安全事件（拦截、脱敏、失败、越权等），
-- 不写入任何演示/随机数据；任务编号用于与业务任务关联追踪。
-- =====================================================================

CREATE TABLE `security_event` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `module`       VARCHAR(20)  NOT NULL COMMENT 'DATA=数据安全 / MODEL=模型安全 / APP=应用安全',
    `category`     VARCHAR(40)  NOT NULL COMMENT '事件类别：ACCESS_DENIED / AI_INPUT_BLOCKED ...',
    `rule_code`    VARCHAR(60)  NOT NULL COMMENT '命中的规则编码',
    `severity`     VARCHAR(10)  NOT NULL DEFAULT 'LOW' COMMENT 'LOW / MEDIUM / HIGH',
    `action`       VARCHAR(20)  NOT NULL COMMENT 'ALLOW / MASK / BLOCK / MANUAL',
    `status`       VARCHAR(20)  NOT NULL COMMENT 'PASS / RISK / BLOCKED / FAILED / PENDING',
    `subject_type` VARCHAR(30)  NULL COMMENT '关联对象类型：AI_GENERATE_TASK / GRADE_TASK / KG_TASK / USER',
    `subject_id`   BIGINT       NULL COMMENT '关联对象编号（业务任务追踪编号）',
    `actor_id`     BIGINT       NULL COMMENT '操作人（可空=系统/未登录）',
    `actor_role`   VARCHAR(20)  NULL,
    `request_id`   VARCHAR(64)  NULL,
    `ip_masked`    VARCHAR(64)  NULL COMMENT '脱敏后的来源 IP',
    `summary`      VARCHAR(500) NOT NULL COMMENT '事件摘要（不含敏感原文）',
    `detail_json`  TEXT         NULL COMMENT '脱敏后的处置详情',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY `idx_se_module_time` (`module`, `created_at`),
    KEY `idx_se_actor` (`actor_id`),
    KEY `idx_se_subject` (`subject_type`, `subject_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci
  COMMENT = '安全中心真实安全事件';
