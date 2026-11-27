-- =====================================================================
-- V1__init_schema.sql  【待审查 · 暂不执行】
-- 用途：创建 23 张表（原 8 张 + 技术补充 15 张）
-- 依据：P0-A《01 ER 设计》《02 数据字典与关系说明》
-- 说明：本脚本不含 CREATE DATABASE / USE，由执行时连接串指定目标库；
--       未来作为 Flyway V1 迁移脚本直接复用（文件名符合 Flyway 规范）。
-- 排序：按外键依赖拓扑排序，可一次性顺序执行。
-- =====================================================================

-- ---------- 1. user 用户表（原） ----------
CREATE TABLE `user` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `account`       VARCHAR(64)     NOT NULL COMMENT '登录账号',
  `password_hash` VARCHAR(100)    NOT NULL COMMENT 'BCrypt加盐哈希，禁止明文',
  `role`          VARCHAR(20)     NOT NULL COMMENT 'STUDENT/TEACHER/ADMIN',
  `real_name`     VARCHAR(50)     NOT NULL COMMENT '姓名',
  `status`        TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '1正常/0禁用',
  `last_login_at` DATETIME(3)     NULL COMMENT '最近登录时间',
  `created_at`    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_account` (`account`),
  KEY `idx_user_role` (`role`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='用户表';

-- ---------- 2. school_class 班级表（补） ----------
CREATE TABLE `school_class` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`            VARCHAR(64)     NOT NULL COMMENT '班级名称',
  `grade`           VARCHAR(20)     NOT NULL COMMENT '年级',
  `school_year`     VARCHAR(20)     NULL COMMENT '学年，如2026-2027',
  `head_teacher_id` BIGINT UNSIGNED NULL COMMENT '班主任',
  `status`          TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '1正常/0停用',
  `created_at`      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_class_head_teacher` (`head_teacher_id`),
  CONSTRAINT `fk_class_head_teacher` FOREIGN KEY (`head_teacher_id`) REFERENCES `user` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='班级表';

-- ---------- 3. class_member 班级成员表（补，数据域鉴权唯一依据） ----------
CREATE TABLE `class_member` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `class_id`    BIGINT UNSIGNED NOT NULL,
  `user_id`     BIGINT UNSIGNED NOT NULL,
  `member_role` VARCHAR(20)     NOT NULL COMMENT 'STUDENT/TEACHER',
  `joined_at`   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_class_member` (`class_id`,`user_id`),
  KEY `idx_member_user` (`user_id`),
  CONSTRAINT `fk_member_class` FOREIGN KEY (`class_id`) REFERENCES `school_class` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_member_user`  FOREIGN KEY (`user_id`)  REFERENCES `user` (`id`)         ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='班级成员/任课关系';

-- ---------- 4. knowledge 知识点表（原+补） ----------
CREATE TABLE `knowledge` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `parent_id`        BIGINT UNSIGNED NULL COMMENT '上级知识点',
  `subject`          VARCHAR(32)     NOT NULL COMMENT '学科',
  `name`             VARCHAR(128)    NOT NULL COMMENT '知识点名称/标签',
  `level`            TINYINT         NOT NULL COMMENT '1学科/2章/3节/4知识点',
  `textbook_version` VARCHAR(32)     NULL COMMENT '教材版本',
  `core_content`     TEXT            NULL COMMENT '核心内容',
  `script`           MEDIUMTEXT      NULL COMMENT '默认微课脚本快照(权威在microcourse)',
  `video_url`        VARCHAR(512)    NULL COMMENT '默认微课视频地址快照',
  `sort_no`          INT             NOT NULL DEFAULT 0,
  `status`           TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '1启用/0停用',
  `created_by`       BIGINT UNSIGNED NULL,
  `created_at`       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_knowledge_subject` (`subject`,`textbook_version`),
  KEY `idx_knowledge_parent` (`parent_id`),
  CONSTRAINT `fk_knowledge_parent` FOREIGN KEY (`parent_id`)  REFERENCES `knowledge` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_knowledge_creator` FOREIGN KEY (`created_by`) REFERENCES `user` (`id`)      ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='知识点表';

-- ---------- 5. knowledge_prerequisite 前置关系（补） ----------
CREATE TABLE `knowledge_prerequisite` (
  `knowledge_id`     BIGINT UNSIGNED NOT NULL COMMENT '当前知识点',
  `prerequisite_id`  BIGINT UNSIGNED NOT NULL COMMENT '前置知识点',
  `created_at`       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`knowledge_id`,`prerequisite_id`),
  CONSTRAINT `fk_kp_knowledge` FOREIGN KEY (`knowledge_id`)    REFERENCES `knowledge` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_kp_prereq`    FOREIGN KEY (`prerequisite_id`) REFERENCES `knowledge` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='知识点前置关系(防环由应用层校验)';

-- ---------- 6. question 试题表（原+补） ----------
CREATE TABLE `question` (
  `id`                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `subject`            VARCHAR(32)     NOT NULL COMMENT '学科',
  `question_type`      VARCHAR(20)     NOT NULL COMMENT 'SINGLE_CHOICE/MULTIPLE_CHOICE/TRUE_FALSE/FILL_BLANK/SHORT_ANSWER',
  `stem`               TEXT            NOT NULL COMMENT '题干',
  `options_json`       JSON            NULL COMMENT '选项[{"key":"A","content":"..."}]',
  `answer`             TEXT            NOT NULL COMMENT '参考答案(学生端不下发)',
  `difficulty`         TINYINT         NOT NULL COMMENT '难度1-5',
  `source_type`        VARCHAR(20)     NOT NULL DEFAULT 'ORIGINAL' COMMENT 'ORIGINAL/VARIANT',
  `source_question_id` BIGINT UNSIGNED NULL COMMENT '变式来源原题',
  `review_status`      VARCHAR(20)     NOT NULL DEFAULT 'APPROVED' COMMENT 'APPROVED/PENDING_REVIEW/REJECTED',
  `ai_warnings_json`   JSON            NULL COMMENT '知识点偏离告警等AI元数据',
  `status`             TINYINT(1)      NOT NULL DEFAULT 1,
  `created_by`         BIGINT UNSIGNED NULL,
  `created_at`         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_question_subject_type` (`subject`,`question_type`),
  KEY `idx_question_review` (`review_status`),
  KEY `idx_question_source` (`source_question_id`),
  CONSTRAINT `fk_question_source`  FOREIGN KEY (`source_question_id`) REFERENCES `question` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_question_creator` FOREIGN KEY (`created_by`)         REFERENCES `user` (`id`)     ON DELETE RESTRICT,
  CONSTRAINT `chk_question_difficulty` CHECK (`difficulty` BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='试题表';

-- ---------- 7. question_knowledge 试题-知识点（补） ----------
CREATE TABLE `question_knowledge` (
  `question_id`  BIGINT UNSIGNED NOT NULL,
  `knowledge_id` BIGINT UNSIGNED NOT NULL,
  `is_primary`   TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否主知识点',
  PRIMARY KEY (`question_id`,`knowledge_id`),
  KEY `idx_qk_knowledge` (`knowledge_id`),
  CONSTRAINT `fk_qk_question`  FOREIGN KEY (`question_id`)  REFERENCES `question` (`id`)  ON DELETE RESTRICT,
  CONSTRAINT `fk_qk_knowledge` FOREIGN KEY (`knowledge_id`) REFERENCES `knowledge` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='试题-知识点多对多';

-- ---------- 8. paper 试卷表（原+补） ----------
CREATE TABLE `paper` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(128)    NOT NULL,
  `subject`     VARCHAR(32)     NOT NULL,
  `total_score` DECIMAL(6,2)    NOT NULL DEFAULT 0.00,
  `status`      VARCHAR(20)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/ARCHIVED',
  `created_by`  BIGINT UNSIGNED NOT NULL,
  `created_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_paper_subject` (`subject`),
  CONSTRAINT `fk_paper_creator` FOREIGN KEY (`created_by`) REFERENCES `user` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='试卷表';

-- ---------- 9. paper_question 试卷-试题（补） ----------
CREATE TABLE `paper_question` (
  `paper_id`    BIGINT UNSIGNED NOT NULL,
  `question_id` BIGINT UNSIGNED NOT NULL,
  `seq`         INT             NOT NULL COMMENT '题序',
  `score`       DECIMAL(6,2)    NOT NULL COMMENT '本题分值',
  PRIMARY KEY (`paper_id`,`question_id`),
  UNIQUE KEY `uk_paper_seq` (`paper_id`,`seq`),
  CONSTRAINT `fk_pq_paper`    FOREIGN KEY (`paper_id`)    REFERENCES `paper` (`id`)    ON DELETE RESTRICT,
  CONSTRAINT `fk_pq_question` FOREIGN KEY (`question_id`) REFERENCES `question` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='试卷-试题(题序/分值)';

-- ---------- 10. assignment 作业表（补） ----------
CREATE TABLE `assignment` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `class_id`    BIGINT UNSIGNED NOT NULL COMMENT '布置班级',
  `paper_id`    BIGINT UNSIGNED NULL COMMENT '来源试卷(可空)',
  `title`       VARCHAR(128)    NOT NULL,
  `description` TEXT            NULL,
  `teacher_id`  BIGINT UNSIGNED NOT NULL COMMENT '布置教师',
  `start_at`    DATETIME(3)     NULL,
  `due_at`      DATETIME(3)     NULL COMMENT '截止时间',
  `status`      VARCHAR(20)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/CLOSED',
  `allow_late`  TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否允许逾期提交',
  `created_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_assignment_class`   (`class_id`,`status`),
  KEY `idx_assignment_teacher` (`teacher_id`),
  CONSTRAINT `fk_assignment_class`   FOREIGN KEY (`class_id`)   REFERENCES `school_class` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_assignment_paper`   FOREIGN KEY (`paper_id`)   REFERENCES `paper` (`id`)        ON DELETE RESTRICT,
  CONSTRAINT `fk_assignment_teacher` FOREIGN KEY (`teacher_id`) REFERENCES `user` (`id`)         ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='作业布置';

-- ---------- 11. assignment_question 作业题目快照（补） ----------
CREATE TABLE `assignment_question` (
  `assignment_id` BIGINT UNSIGNED NOT NULL,
  `question_id`   BIGINT UNSIGNED NOT NULL,
  `seq`           INT             NOT NULL,
  `score`         DECIMAL(6,2)    NOT NULL COMMENT '发布时快照分值',
  PRIMARY KEY (`assignment_id`,`question_id`),
  UNIQUE KEY `uk_assignment_seq` (`assignment_id`,`seq`),
  CONSTRAINT `fk_aq_assignment` FOREIGN KEY (`assignment_id`) REFERENCES `assignment` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_aq_question`   FOREIGN KEY (`question_id`)   REFERENCES `question` (`id`)   ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='作业题目快照(发布后不可改)';

-- ---------- 12. submission 提交批次（补） ----------
CREATE TABLE `submission` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `assignment_id` BIGINT UNSIGNED NOT NULL,
  `student_id`    BIGINT UNSIGNED NOT NULL,
  `attempt_no`    INT             NOT NULL COMMENT '第几次作答,从1开始',
  `status`        VARCHAR(20)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/GRADING/GRADED/REVIEWING',
  `total_score`   DECIMAL(6,2)    NULL,
  `submitted_at`  DATETIME(3)     NULL,
  `graded_at`     DATETIME(3)     NULL,
  `created_at`    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_submission_attempt` (`assignment_id`,`student_id`,`attempt_no`),
  KEY `idx_submission_student` (`student_id`,`created_at`),
  CONSTRAINT `fk_submission_assignment` FOREIGN KEY (`assignment_id`) REFERENCES `assignment` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_submission_student`    FOREIGN KEY (`student_id`)    REFERENCES `user` (`id`)       ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='提交批次';

-- ---------- 13. answer_record 答题记录（原+补） ----------
CREATE TABLE `answer_record` (
  `id`                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `submission_id`           BIGINT UNSIGNED NOT NULL,
  `student_id`              BIGINT UNSIGNED NOT NULL,
  `question_id`             BIGINT UNSIGNED NOT NULL,
  `answer_type`             VARCHAR(20)     NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/OPTION/IMAGE(Q5扩展位)',
  `student_answer`          TEXT            NULL,
  `score`                   DECIMAL(6,2)    NULL COMMENT 'AI得分',
  `confidence`              DECIMAL(5,4)    NULL COMMENT '置信度,仅后端写入',
  `confidence_detail_json`  JSON            NULL COMMENT '置信度计算依据(Q7)',
  `ai_analysis`             TEXT            NULL COMMENT 'AI解析',
  `grade_status`            VARCHAR(20)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/GRADING/GRADED/FAILED',
  `review_status`           VARCHAR(20)     NOT NULL DEFAULT 'NONE' COMMENT 'NONE/PENDING/REVIEWED',
  `reviewed_score`          DECIMAL(6,2)    NULL COMMENT '教师复核得分(覆盖AI)',
  `reviewed_comment`        VARCHAR(500)    NULL,
  `reviewed_by`             BIGINT UNSIGNED NULL,
  `reviewed_at`             DATETIME(3)     NULL,
  `created_at`              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_answer_submission` (`submission_id`),
  KEY `idx_answer_student`    (`student_id`,`created_at`),
  KEY `idx_answer_question`   (`question_id`),
  KEY `idx_answer_review`     (`review_status`,`confidence`),
  CONSTRAINT `fk_answer_submission` FOREIGN KEY (`submission_id`) REFERENCES `submission` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_answer_student`    FOREIGN KEY (`student_id`)    REFERENCES `user` (`id`)       ON DELETE RESTRICT,
  CONSTRAINT `fk_answer_question`   FOREIGN KEY (`question_id`)   REFERENCES `question` (`id`)   ON DELETE RESTRICT,
  CONSTRAINT `fk_answer_reviewer`   FOREIGN KEY (`reviewed_by`)   REFERENCES `user` (`id`)       ON DELETE RESTRICT,
  CONSTRAINT `chk_answer_confidence` CHECK (`confidence` IS NULL OR (`confidence` BETWEEN 0 AND 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='答题记录';

-- ---------- 14. error_tag 错因标签字典（补） ----------
CREATE TABLE `error_tag` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `code`        VARCHAR(32)     NOT NULL COMMENT '编码,如CONCEPT_MISS',
  `name`        VARCHAR(64)     NOT NULL,
  `subject`     VARCHAR(32)     NULL COMMENT '适用学科,空为通用',
  `description` VARCHAR(255)    NULL,
  `sort_no`     INT             NOT NULL DEFAULT 0,
  `active`      TINYINT(1)      NOT NULL DEFAULT 1,
  `created_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_error_tag_code` (`code`),
  KEY `idx_error_tag_subject` (`subject`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='错因标签字典';

-- ---------- 15. answer_error_tag 答题-错因（补） ----------
CREATE TABLE `answer_error_tag` (
  `answer_id`    BIGINT UNSIGNED NOT NULL,
  `error_tag_id` BIGINT UNSIGNED NOT NULL,
  `is_primary`   TINYINT(1)      NOT NULL DEFAULT 0,
  PRIMARY KEY (`answer_id`,`error_tag_id`),
  KEY `idx_aet_tag` (`error_tag_id`),
  CONSTRAINT `fk_aet_answer` FOREIGN KEY (`answer_id`)    REFERENCES `answer_record` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_aet_tag`    FOREIGN KEY (`error_tag_id`) REFERENCES `error_tag` (`id`)     ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='答题-错因多对多';

-- ---------- 16. chat_session 答疑会话（原+补） ----------
CREATE TABLE `chat_session` (
  `id`                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `student_id`          BIGINT UNSIGNED NOT NULL,
  `related_question_id` BIGINT UNSIGNED NULL,
  `title`               VARCHAR(128)    NULL COMMENT '会话标题(首问摘要)',
  `context_json`        JSON            NULL COMMENT '上下文快照',
  `status`              VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/CLOSED',
  `last_message_at`     DATETIME(3)     NULL,
  `created_at`          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_chat_student`  (`student_id`,`updated_at`),
  KEY `idx_chat_question` (`related_question_id`),
  CONSTRAINT `fk_chat_student`  FOREIGN KEY (`student_id`)          REFERENCES `user` (`id`)     ON DELETE RESTRICT,
  CONSTRAINT `fk_chat_question` FOREIGN KEY (`related_question_id`) REFERENCES `question` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='答疑会话';

-- ---------- 17. chat_message 会话消息（补） ----------
CREATE TABLE `chat_message` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `session_id`    BIGINT UNSIGNED NOT NULL,
  `role`          VARCHAR(20)     NOT NULL COMMENT 'USER/ASSISTANT',
  `content`       TEXT            NOT NULL COMMENT '已过滤内容',
  `blocked`       TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否因索要完整答案被拦截',
  `filter_reason` VARCHAR(100)    NULL,
  `request_id`    VARCHAR(64)     NULL COMMENT '与ai_audit_log绑定',
  `created_at`    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_chat_msg_session` (`session_id`,`id`),
  KEY `idx_chat_msg_request` (`request_id`),
  CONSTRAINT `fk_chat_msg_session` FOREIGN KEY (`session_id`) REFERENCES `chat_session` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='会话消息(每轮)';

-- ---------- 18. microcourse 微课资源（补） ----------
CREATE TABLE `microcourse` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `knowledge_id`   BIGINT UNSIGNED NOT NULL,
  `title`          VARCHAR(128)    NOT NULL,
  `script_content` MEDIUMTEXT      NULL COMMENT '分镜脚本',
  `script_status`  VARCHAR(20)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PENDING_REVIEW/APPROVED/REJECTED',
  `reviewed_by`    BIGINT UNSIGNED NULL,
  `reviewed_at`    DATETIME(3)     NULL,
  `video_url`      VARCHAR(512)    NULL COMMENT '视频地址(Q12存储待定)',
  `video_status`   VARCHAR(20)     NOT NULL DEFAULT 'NONE' COMMENT 'NONE/GENERATING/SUCCESS/FAILED',
  `visibility`     VARCHAR(20)     NOT NULL DEFAULT 'PRIVATE' COMMENT 'PRIVATE/PUBLIC',
  `owner_id`       BIGINT UNSIGNED NOT NULL COMMENT '创建教师',
  `version`        INT             NOT NULL DEFAULT 1,
  `created_at`     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_micro_knowledge`  (`knowledge_id`),
  KEY `idx_micro_visibility` (`visibility`,`video_status`),
  CONSTRAINT `fk_micro_knowledge` FOREIGN KEY (`knowledge_id`) REFERENCES `knowledge` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_micro_owner`     FOREIGN KEY (`owner_id`)     REFERENCES `user` (`id`)      ON DELETE RESTRICT,
  CONSTRAINT `fk_micro_reviewer`  FOREIGN KEY (`reviewed_by`)  REFERENCES `user` (`id`)      ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='微课资源与脚本';

-- ---------- 19. microcourse_task 视频任务（补） ----------
CREATE TABLE `microcourse_task` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `microcourse_id`   BIGINT UNSIGNED NOT NULL,
  `provider`         VARCHAR(32)     NOT NULL COMMENT '供应商标识',
  `external_task_id` VARCHAR(128)    NULL COMMENT '第三方任务ID',
  `status`           VARCHAR(20)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/SUCCESS/FAILED/CANCELED',
  `progress`         TINYINT         NULL COMMENT '0-100',
  `error_msg`        VARCHAR(500)    NULL COMMENT '失败原因(脱敏)',
  `retry_count`      INT             NOT NULL DEFAULT 0,
  `request_id`       VARCHAR(64)     NULL,
  `created_at`       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `finished_at`      DATETIME(3)     NULL,
  PRIMARY KEY (`id`),
  KEY `idx_mtask_external` (`external_task_id`),
  KEY `idx_mtask_status`   (`status`),
  KEY `idx_mtask_request`  (`request_id`),
  CONSTRAINT `fk_mtask_microcourse` FOREIGN KEY (`microcourse_id`) REFERENCES `microcourse` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `chk_mtask_progress` CHECK (`progress` IS NULL OR (`progress` BETWEEN 0 AND 100))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='文生视频异步任务';

-- ---------- 20. file_record 文件记录（补） ----------
CREATE TABLE `file_record` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `uploader_id`   BIGINT UNSIGNED NOT NULL,
  `biz_type`      VARCHAR(32)     NOT NULL COMMENT 'QUESTION_IMPORT/MICROCOURSE/EXPORT',
  `original_name` VARCHAR(255)    NOT NULL COMMENT '原始文件名(展示用)',
  `stored_name`   VARCHAR(128)    NOT NULL COMMENT '服务端生成文件名',
  `storage_path`  VARCHAR(512)    NOT NULL COMMENT '非Web可执行目录',
  `mime_type`     VARCHAR(128)    NOT NULL,
  `size_bytes`    BIGINT          NOT NULL,
  `sha256`        CHAR(64)        NOT NULL COMMENT '内容哈希',
  `status`        VARCHAR(20)     NOT NULL DEFAULT 'TEMP' COMMENT 'TEMP/COMMITTED/DELETED',
  `expire_at`     DATETIME(3)     NULL COMMENT '临时文件清理时间',
  `created_at`    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_file_stored_name` (`stored_name`),
  KEY `idx_file_sha256` (`sha256`),
  KEY `idx_file_status` (`status`),
  CONSTRAINT `fk_file_uploader` FOREIGN KEY (`uploader_id`) REFERENCES `user` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='上传文件与临时文件';

-- ---------- 21. question_import_task docx解析任务（补） ----------
CREATE TABLE `question_import_task` (
  `id`                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `uploader_id`         BIGINT UNSIGNED NOT NULL,
  `file_id`             BIGINT UNSIGNED NOT NULL,
  `status`              VARCHAR(20)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARSING/PARSED/CONFIRMED/FAILED',
  `parsed_result_path`  VARCHAR(512)    NULL COMMENT '结构化解析结果路径',
  `question_count`      INT             NULL,
  `error_msg`           VARCHAR(500)    NULL,
  `created_at`          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `finished_at`         DATETIME(3)     NULL,
  PRIMARY KEY (`id`),
  KEY `idx_import_status` (`status`),
  CONSTRAINT `fk_import_uploader` FOREIGN KEY (`uploader_id`) REFERENCES `user` (`id`)        ON DELETE RESTRICT,
  CONSTRAINT `fk_import_file`     FOREIGN KEY (`file_id`)     REFERENCES `file_record` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='docx解析任务与预览结果';

-- ---------- 22. ai_audit_log AI审计日志（原+补，只增） ----------
-- 注意：按设计 user_id/session_id 不设外键，避免用户删除影响历史审计
CREATE TABLE `ai_audit_log` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `request_id`    VARCHAR(64)     NOT NULL COMMENT 'Web请求ID,服务端生成',
  `user_id`       BIGINT UNSIGNED NULL COMMENT '用户ID(可空,系统任务)',
  `session_id`    BIGINT UNSIGNED NULL,
  `call_type`     VARCHAR(20)     NOT NULL COMMENT 'LLM_CHAT/LLM_GRADE/LLM_VARIANT/VIDEO等',
  `provider`      VARCHAR(32)     NOT NULL,
  `model_name`    VARCHAR(64)     NULL,
  `prompt_input`  MEDIUMTEXT      NULL COMMENT '入参(脱敏后)',
  `model_output`  MEDIUMTEXT      NULL COMMENT '模型输出(脱敏后)',
  `status`        VARCHAR(20)     NOT NULL COMMENT 'SUCCESS/FAILED/TIMEOUT/BLOCKED',
  `error_code`    VARCHAR(64)     NULL,
  `duration_ms`   INT             NULL,
  `input_masked`  TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '是否已脱敏',
  `ip`            VARCHAR(64)     NULL,
  `prev_hash`     CHAR(64)        NULL COMMENT '上一条记录哈希,首条为64个0',
  `record_hash`   CHAR(64)        NOT NULL COMMENT '本条记录哈希',
  `created_at`    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_record_hash` (`record_hash`),
  KEY `idx_ai_request`   (`request_id`),
  KEY `idx_ai_user_time` (`user_id`,`created_at`),
  KEY `idx_ai_created`   (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI审计日志(应用账号仅INSERT/SELECT)';

-- ---------- 23. web_operation_log Web操作日志（原+补，只增） ----------
CREATE TABLE `web_operation_log` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `request_id`     VARCHAR(64)     NOT NULL COMMENT '全局请求ID',
  `user_id`        BIGINT UNSIGNED NULL,
  `operation_type` VARCHAR(32)     NOT NULL COMMENT 'LOGIN/SUBMIT/REVIEW/EXPORT等',
  `module`         VARCHAR(32)     NULL,
  `method`         VARCHAR(10)     NULL,
  `path`           VARCHAR(255)    NULL COMMENT '不含查询参数敏感值',
  `target_type`    VARCHAR(32)     NULL,
  `target_id`      VARCHAR(64)     NULL,
  `status_code`    INT             NULL,
  `duration_ms`    INT             NULL,
  `ip`             VARCHAR(64)     NULL,
  `created_at`     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_web_request` (`request_id`),
  KEY `idx_web_user`    (`user_id`,`created_at`),
  KEY `idx_web_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Web操作日志(应用账号仅INSERT/SELECT)';

-- =====================================================================
-- 表创建顺序自检：23 张，与 01-ER设计.md 第 2 节一致
-- =====================================================================
