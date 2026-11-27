-- =====================================================================
-- V6__llm_model_config.sql
-- 用途：V2.11 M1 统一大模型调用管理机制——大模型配置表
-- 变更：新建 llm_model 表（管理员在「大模型配置」页面维护）
--   scene 取值：CHAT(答疑) / GRADE(批改) / VARIANT(出题) / SCRIPT(微课脚本) / VIDEO(视频) / GENERAL(通用)
--   is_default：全局默认模型，全表至多一条为 1（由服务层保证）
--   api_key 仅后端存储与使用，任何接口不以明文返回前端
-- 影响：仅新建表，不修改任何现有表，不改动任何现有数据
-- =====================================================================

CREATE TABLE `llm_model` (
  `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`       VARCHAR(64)  NOT NULL COMMENT '模型显示名(唯一)',
  `provider`   VARCHAR(32)  NOT NULL DEFAULT 'openai-compatible' COMMENT '供应商标识',
  `base_url`   VARCHAR(255) NOT NULL COMMENT 'OpenAI兼容接口地址,如 https://api.example.com/v1',
  `api_key`    VARCHAR(512) NOT NULL COMMENT '密钥,仅后端存储,返回前端时脱敏',
  `model_id`   VARCHAR(128) NOT NULL COMMENT '实际模型标识,如 glm-4.6 / deepseek-chat',
  `scene`      VARCHAR(32)  NOT NULL DEFAULT 'GENERAL' COMMENT 'CHAT/GRADE/VARIANT/SCRIPT/VIDEO/GENERAL',
  `enabled`    TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '1启用/0停用',
  `is_default` TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '全局默认,全表至多一条为1',
  `remark`     VARCHAR(255) NULL COMMENT '备注',
  `created_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_llm_model_name` (`name`),
  KEY `idx_llm_model_scene` (`scene`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='大模型配置(V2.11 M1,管理员维护)';
