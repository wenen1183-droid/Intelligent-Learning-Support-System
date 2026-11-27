# V2.11 M4 — 任务清单

- [x] 开工备份（D:\project_backup\smartstudy\）
- [x] 后端：AiGeneratePreviewRequest/AiQuestionDraft/AiGeneratePreviewResponse/AiGenerateSaveRequest/AdjustScoreRequest DTO
- [x] 后端：QuestionService.previewVariants（不入库预览，支持题库/手动母题与模型选择）
- [x] 后端：QuestionService.saveGenerated（APPROVED + VARIANT 溯源批量保存）
- [x] 后端：QuestionController 2 端点（AI_QUESTION_PREVIEW/AI_QUESTION_SAVE）
- [x] 后端：AnswerRecord 恢复人工调分字段；recalcTotal 人工分优先；regrade 清除人工分
- [x] 后端：SubmissionService.adjustAnswerScore + SubmissionController PUT 端点（SUBMISSION_ADJUST_SCORE）
- [x] 后端：mvn 离线编译通过（含一次旧包重编译修正）
- [x] 前端：QuestionBankView AI 出题三步可视化对话框（含工具栏与行入口）
- [x] 前端：教师 AssignmentsView 批改详情弹窗 + 人工调分弹窗 + 重新批改按钮
- [x] 前端：questions.ts/assignments.ts/types/api.ts 类型与 API
- [x] 前端：vue-tsc 严格模式构建通过
- [x] 冒烟测试 _m4_smoke.ps1：26/26 PASS
- [x] 浏览器实测：AI 出题流程 10/10 PASS、批改详情与调分 8/8 PASS
- [x] 测试数据清理（m4_ 前缀，含外键顺序修正）
- [x] 收工备份
