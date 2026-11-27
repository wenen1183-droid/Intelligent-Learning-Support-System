-- =====================================================================
-- V8__knowledge_graph_foundation.sql —— V2.11 M5 第一步：AI 知识图解基础
-- 需求变更：原 M5「AIGC 微课增强」调整为「AI 知识图解」。
-- 本迁移只做增量建设，不修改、不删除 microcourse / microcourse_task 等
-- 历史微课表和数据（历史微课记录与资源全部保留兼容）。
-- 新流程：班级高频错题 → 教师选择知识点 → 生成图解内容方案 → 教师确认
--         → 生成图解图片 → 自动合成 PDF → 教师预览并下发 → 学生查看。
-- 本步骤仅建立任务/图片数据基础，不写入任何虚假生成结果。
-- =====================================================================

-- 知识图解任务（grade_task 模式）
CREATE TABLE knowledge_graph_task (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  class_id BIGINT NOT NULL COMMENT '来源班级',
  teacher_id BIGINT NOT NULL COMMENT '创建教师',
  title VARCHAR(128) NOT NULL COMMENT '图解标题',
  knowledge_ids VARCHAR(512) NOT NULL COMMENT '教师选择的知识点 ID，逗号分隔',
  source_answer_ids VARCHAR(512) NULL COMMENT '来源高频错题 answer_record ID，逗号分隔（下一步接入）',
  content_model_id BIGINT NULL COMMENT '内容规划模型（文本类）',
  image_model_id BIGINT NULL COMMENT '图像生成模型',
  content_plan TEXT NULL COMMENT '图解内容方案',
  plan_version INT NOT NULL DEFAULT 0 COMMENT '方案版本号，教师每次重新规划递增',
  plan_confirmed_at DATETIME NULL COMMENT '教师确认方案时间',
  planned_image_count INT NOT NULL DEFAULT 0 COMMENT '计划图片数量',
  done_image_count INT NOT NULL DEFAULT 0 COMMENT '已完成图片数量（支持“正在生成第 X 张，共 N 张”）',
  status VARCHAR(20) NOT NULL DEFAULT 'PLANNING' COMMENT '任务状态：PLANNING 待规划 / PLANNED 方案已确认 / GENERATING 生成中 / PARTIAL 部分失败 / COMPLETED 全部完成 / FAILED 失败',
  error_msg VARCHAR(500) NULL COMMENT '任务级失败原因',
  pdf_url VARCHAR(500) NULL COMMENT '合成 PDF 资源地址（下一步实现）',
  publish_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '发布状态：DRAFT 未下发 / PUBLISHED 已下发',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_kgt_class (class_id),
  KEY idx_kgt_teacher (teacher_id),
  KEY idx_kgt_status (status)
) COMMENT 'AI 知识图解任务（V2.11 M5）';

-- 知识图解逐张图片结果（grade_task_item 模式；支持刷新恢复、失败单独重试）
CREATE TABLE knowledge_graph_image (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  task_id BIGINT NOT NULL COMMENT '所属图解任务',
  seq INT NOT NULL COMMENT '第几张（1 起）',
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待处理 / RUNNING 生成中 / DONE 已完成 / FAILED 失败',
  prompt TEXT NULL COMMENT '本图生成提示词（教师确认方案后写入）',
  image_url VARCHAR(500) NULL COMMENT '生成图片地址（真实生成后写入）',
  error_msg VARCHAR(500) NULL COMMENT '失败原因',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_kgi_task (task_id, seq)
) COMMENT 'AI 知识图解逐张图片结果（V2.11 M5）';
