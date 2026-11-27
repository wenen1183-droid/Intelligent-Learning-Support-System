-- =====================================================================
-- Clear all three-end test data.
-- Keep: user / school_class / class_member / knowledge /
--       knowledge_prerequisite / error_tag / llm_model
-- Keep: the earliest 10 active non-variant parent questions
-- Clear: everything else, including audit and security records
-- =====================================================================

SELECT 'BEFORE' AS stage;
SELECT (SELECT COUNT(*) FROM question) AS questions,
       (SELECT COUNT(*) FROM question WHERE source_type <> 'VARIANT' AND status = 1) AS active_parent,
       (SELECT COUNT(*) FROM `user`) AS users,
       (SELECT COUNT(*) FROM school_class) AS classes,
       (SELECT COUNT(*) FROM assignment) AS assignments,
       (SELECT COUNT(*) FROM submission) AS submissions,
       (SELECT COUNT(*) FROM answer_record) AS answers,
       (SELECT COUNT(*) FROM chat_session) AS chat_sessions,
       (SELECT COUNT(*) FROM microcourse) AS microcourses,
       (SELECT COUNT(*) FROM knowledge_graph_task) AS kg_tasks,
       (SELECT COUNT(*) FROM ai_generate_task) AS ai_tasks,
       (SELECT COUNT(*) FROM grade_task) AS grade_tasks,
       (SELECT COUNT(*) FROM security_event) AS security_events;

CREATE TEMPORARY TABLE keep_question (id BIGINT UNSIGNED NOT NULL PRIMARY KEY);
INSERT INTO keep_question (id)
SELECT id FROM question
WHERE source_type <> 'VARIANT' AND status = 1
ORDER BY id ASC
LIMIT 10;

SELECT COUNT(*) AS keep_questions FROM keep_question;

START TRANSACTION;

-- grading / answers
DELETE FROM answer_error_tag;
DELETE FROM grade_task_item;
DELETE FROM answer_record;
DELETE FROM submission;

-- assignments / papers
DELETE FROM assignment_question;
DELETE FROM assignment;
DELETE FROM paper_question;
DELETE FROM paper;

-- chat
DELETE FROM chat_message;
DELETE FROM chat_session;

-- microcourse
DELETE FROM microcourse_task;
DELETE FROM microcourse;

-- knowledge graph
DELETE FROM knowledge_graph_image;
DELETE FROM knowledge_graph_task;

-- AI generation / grading tasks
DELETE FROM ai_generate_task_item;
DELETE FROM ai_generate_task;
DELETE FROM grade_task;

-- import and files
DELETE FROM question_import_task;
DELETE FROM file_record;

-- security and audit
DELETE FROM ai_security_check;
DELETE FROM security_event;
DELETE FROM ai_audit_log;
DELETE FROM web_operation_log;

-- question bank: keep only the selected parents
DELETE qk FROM question_knowledge qk
LEFT JOIN keep_question k ON k.id = qk.question_id
WHERE k.id IS NULL;

-- break the self reference before deleting questions
UPDATE question q
LEFT JOIN keep_question k ON k.id = q.id
SET q.source_question_id = NULL
WHERE k.id IS NULL;

DELETE q FROM question q
LEFT JOIN keep_question k ON k.id = q.id
WHERE k.id IS NULL;

COMMIT;

DROP TEMPORARY TABLE keep_question;

SELECT 'AFTER' AS stage;
SELECT (SELECT COUNT(*) FROM question) AS questions,
       (SELECT COUNT(*) FROM question WHERE source_type = 'VARIANT') AS variants_left,
       (SELECT COUNT(*) FROM `user`) AS users,
       (SELECT COUNT(*) FROM school_class) AS classes,
       (SELECT COUNT(*) FROM assignment) AS assignments,
       (SELECT COUNT(*) FROM submission) AS submissions,
       (SELECT COUNT(*) FROM answer_record) AS answers,
       (SELECT COUNT(*) FROM chat_session) AS chat_sessions,
       (SELECT COUNT(*) FROM microcourse) AS microcourses,
       (SELECT COUNT(*) FROM knowledge_graph_task) AS kg_tasks,
       (SELECT COUNT(*) FROM ai_generate_task) AS ai_tasks,
       (SELECT COUNT(*) FROM grade_task) AS grade_tasks,
       (SELECT COUNT(*) FROM security_event) AS security_events,
       (SELECT COUNT(*) FROM ai_audit_log) AS audit_logs;

SELECT id, subject, question_type, LEFT(stem, 50) AS stem
FROM question
ORDER BY id ASC;
