# V2.11 M3 — 删除教师端待复核模块 规格

## 需求（用户确认方案）

彻底删除教师端待复核模块，不再保留教师人工复核业务流程，但不得误删正常的 AI 作业批改功能。

## 删除范围

### 后端
- `ReviewTaskController.java`（/api/v1/review-tasks 全部端点）
- `ReviewService.java` 的 page()/review()（复核流程）
- `ReviewTaskItem.java`、`ReviewRequest.java`（复核 DTO）
- `GradingService`：REVIEWING 状态、PENDING 复核标记（REVIEW_THRESHOLD）、effectiveScore 复核分逻辑
- `SubmissionService.regrade`：REVIEWING 状态判断、reviewStatus 重置
- `SubmissionDetailResponse.AnswerView`：reviewStatus/reviewedScore/reviewedComment 字段
- `AnalyticsService`：REVIEWING 统计口径、REVIEWED 复核分优先逻辑
- `AnswerRecord` 实体：reviewedScore/reviewedComment/reviewedBy/reviewedAt 死字段

### 前端
- `ReviewView.vue`（整页删除）
- `/teacher/review` 路由、「待复核」菜单
- `api/assignments.ts`：pageReviewTasks/reviewAnswer
- `types/api.ts`：ReviewTask 类型、AnswerItem 复核字段
- `AssignmentDetailView.vue`：待教师复核 tag、教师复核意见行
- `format.ts` reviewStatusLabels：NONE/PENDING 键

## 保留范围（关键）

- AI 作业批改全流程（submit → 异步批改 → GRADED → 分数/AI 点评/错误标签）
- 学生错题本（ReviewService.wrongQuestions 迁移至新 `WrongQuestionService`）
- `answer_record` 数据库复核列（保留，恒 NONE，不做迁移）
- `Question.reviewStatus`（题库审核流程，与答题复核无关）
- `Microcourse` 的 reviewedBy/reviewedAt（微课审核，无关）
- 数据库不做任何 schema 变更

## 行为变更

- 低置信度批改（confidence < 0.7）不再置 PENDING，直接 GRADED（含 mock 模式）
- 提交状态机：DRAFT/SUBMITTED/GRADING/GRADED（无 REVIEWING）
- 存量 REVIEWING 状态数据（开发库测试数据）不做迁移，统计口径仅取 GRADED
