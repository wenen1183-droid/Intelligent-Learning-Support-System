# V2.11 M4 — 题库可视化 AI 出题 + 批改可视化/人工调分 规格

## 需求（用户确认方案）

教师端题库管理增加可视化 AI 出题流程：母题输入或选择 → 参数及模型选择 → 真实生成状态 → 题目预览与编辑 → 勾选需要的题目 → 教师确认保存。同时落实 AI 批改流程可视化，复用现有批改能力；低置信度成绩缺少人工处理能力时在现有作业详情中最小化补齐（人工调分）。

## 后端新增

- `POST /api/v1/questions/ai-generate/preview`：生成候选题目**不入库**，返回 drafts（含 stem/options/answer/difficulty）+ warnings + demoMode 标记。母题来源二选一：sourceQuestionId（题库母题，需可见性校验、不允许基于变式再生成）或 source（手动输入母题）。走 AiGateway.generateVariant(stem, options, answer, knowledge, modelId)，支持模型选择。
- `POST /api/v1/questions/ai-generate/save`：批量保存教师勾选编辑后的题目，sourceType=VARIANT、reviewStatus=APPROVED（教师确认即审核通过）、visibility=PRIVATE、保留 sourceQuestionId 溯源。
- `PUT /api/v1/submissions/{id}/answers/{answerId}/score`：教师人工调整单题得分。写入 reviewed_score/reviewed_comment/reviewed_by/reviewed_at，重算提交总分（人工分优先）。校验：本班教师、提交 GRADED、得分不超过该题满分。重新批改（regrade）会清除人工分。

## 后端修改

- `QuestionService`：+previewVariants/saveGenerated/convertOptions；resolveDifficulty 改为通用 min/max 参数（两种请求复用）
- `QuestionController`：+2 端点（@WebOperation AI_QUESTION_PREVIEW / AI_QUESTION_SAVE）
- `AnswerRecord` 实体：恢复 reviewedScore/reviewedComment/reviewedBy/reviewedAt 字段（M3 删除的复核队列不恢复，仅用于人工调分，列本来就在库中）
- `GradingService.recalcTotal`：单题有效得分 = 人工调整分 ?? AI 批改分
- `SubmissionService`：+adjustAnswerScore；regrade 重置时用 LambdaUpdateWrapper 清空人工分（重批以 AI 结果为准）
- `SubmissionDetailResponse.AnswerView`：+reviewedScore/reviewedComment（教师侧返回，学生侧恒 null）

## 前端修改

- `QuestionBankView.vue`：新增「AI 出题」对话框（el-steps 三步：母题与参数 → AI 生成 → 预览编辑与保存）。母题来源支持题库选择/手动输入；参数含数量（1-10）、难度范围、知识点、模型下拉（/llm-models/options?scene=VARIANT）；生成中显示真实加载状态与耗时；预览卡片支持勾选、编辑题干/选项/答案/难度；保存后自动刷新题库列表。工具栏与每行操作均有入口。
- `AssignmentsView.vue`（教师）：提交列表新增「批改详情」弹窗（学生/状态/总分摘要 + 重新批改按钮 + 每题题干/学生作答/参考答案/AI 得分/置信度/AI 点评/错误标签）与「调整得分」小弹窗（分数上限为该题满分、可选说明），调分后实时刷新详情与列表。
- `api/questions.ts`：+previewAiQuestions/saveAiQuestions；`api/assignments.ts`：+adjustAnswerScore
- `types/api.ts`：+AiQuestionDraft/AiGeneratePreviewPayload/AiGeneratePreviewResult/AiGenerateSavePayload；AnswerItem+reviewedScore/reviewedComment

## 与 M3 的边界（重要）

M3 删除的是「待复核队列 + 低置信度自动 PENDING 流程」。M4 的人工调分是教师**主动**的单题得分修正能力（用户明确要求的最小化补齐），不恢复任何待复核队列/页面/自动标记。

## 测试

- 后端编译、前端 vue-tsc 构建通过
- `backend/_m4_smoke.ps1`：26/26 PASS（预览不入库、demoMode 标记、保存溯源、学生提交 GRADED、学生侧 reviewedScore 恒 null、教师调分重算总分、超满分 400、重批清人工分）
- 浏览器实测：AI 出题 3 步流程（选母题→生成→预览编辑勾选→保存入库刷新）10/10 PASS；批改详情+人工调分（详情展示、调分 8 分、标签与总分 8/20 实时更新）8/8 PASS
- 测试数据清理：m4_ 账号、母题/变式题、提交记录全部删除，原有数据完好
