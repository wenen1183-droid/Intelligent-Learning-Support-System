# V2.11 M3 — 任务清单

- [x] 开工备份（D:\project_backup\smartstudy\ 时间戳文件夹）
- [x] 后端：新建 WrongQuestionService（错题本迁移），WrongQuestionController 改依赖
- [x] 后端：删除 ReviewTaskController/ReviewService/ReviewTaskItem/ReviewRequest
- [x] 后端：GradingService 去 REVIEWING/PENDING/effectiveScore 复核分支
- [x] 后端：SubmissionService.regrade 仅允许 GRADED
- [x] 后端：SubmissionDetailResponse.AnswerView 删复核字段
- [x] 后端：AnalyticsService 口径仅 GRADED、得分直取批改分
- [x] 后端：Submission/AnswerRecord 实体注释与死字段清理
- [x] 后端：mvn 离线编译通过
- [x] 前端：删 ReviewView.vue/路由/菜单
- [x] 前端：api/assignments.ts、types/api.ts 清理
- [x] 前端：AssignmentDetailView 删复核展示；format.ts 字典清理
- [x] 前端：vue-tsc 严格模式构建通过
- [x] 冒烟测试 _m3_smoke.ps1：14/14 PASS（含低置信度批改→GRADED 关键回归点）
- [x] 浏览器实测：教师菜单无待复核、/teacher/review 404、学生详情页无复核元素
- [x] 测试数据清理（仅 m3_ 前缀账号与其提交记录）
- [x] 收工备份
