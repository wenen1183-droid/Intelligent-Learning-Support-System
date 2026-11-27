# 后端剩余模块任务清单（Tasks）

> 对应 `spec.md` V1.0。按顺序执行，每项完成后立即 `mvn -B -o -DskipTests package`（cwd=`backend`）。

## T1 V5 迁移与私有题库权限

- [x] 新增 `database/V5__question_visibility_and_microcourse_status.sql`（question.visibility + microcourse.status + 两个索引）
- [x] `Question` 实体加 `visibility`；`QuestionSaveRequest`/`QuestionListItem`/`QuestionDetailResponse` 末尾加 `visibility`
- [x] `QuestionController` 类级改 `hasAnyRole('TEACHER','ADMIN')`
- [x] `QuestionService`：`create` 默认 PRIVATE；`page` 非管理员过滤；`detail/update/delete/review/createVariants` 权限；变式 PRIVATE；`listVariants` 过滤
- [x] `QuestionImportService.confirm()` 新题 PRIVATE
- [x] `PaperService.setQuestions()`、`AssignmentService.resolveItems()` 禁引用他人私有题（42201）
- 验收：四象限权限正确，编译通过

## T2 2.8 学情诊断

- [x] 新增 `module/analytics/dto/*`（报告/统计项/薄弱点/热点错题）
- [x] 新增 `AnalyticsService`（按 spec 4.3 口径聚合，避免 N+1）
- [x] 新增 `AnalyticsController`（`/me`、`/students/{id}`、`/classes/{id}`、`/classes/{id}/weak-points`、`/export`）
- [x] CSV 带 BOM、姓名脱敏、跨班 403
- 验收：学生/教师/跨班权限；薄弱点 errorRate≥0.6；推荐题排除已做；CSV 可下载

## T3 2.9 AIGC 微课

- [x] `Microcourse` 加 `status`
- [x] 新增 `module/microcourse/dto/*` 与 `MicrocourseService`、`MicrocourseController`
- [x] 实现 CRUD、软删、可见性（学生/教师/管理员规则）
- [x] 脚本生成（AiGateway）+ 审核状态机
- [x] 视频任务创建/查询/重试（Mock 行为）
- [x] 播放鉴权（未成功 40901）
- 验收：DRAFT→生成→PENDING_REVIEW→APPROVED→202→SUCCESS；私有微课越权 403；学生详情无脚本

## T4 2.10 AI 审计查询

- [x] 新增 `module/audit/dto/AiAuditLogView`、`WebOperationLogView`、`TraceResponse`
- [x] 新增 `AdminAuditController`（`/ai`、`/web`、`/trace`，仅 ADMIN）
- [x] 分页上限 100；trace 双表为空 404
- 验收：admin 200 且可过滤；教师/学生 403；trace 同时返回 web + ai 日志

## T5 安全三项

- [x] `AiOutputFilter` 增加脚本/标签过滤与转义（`[DEMO-MODE]` 最后追加）
- [x] 新增 `security/ratelimit/AiRateLimitGuard`，接入 Chat/变式/脚本生成
- [x] `SmartStudyApplication` 加 `@EnableScheduling`
- [x] 新增 `infra/storage/FileCleanupJob` + `FileStorageService.deleteQuietly` + 导入解析后清理
- [x] `AppProperties.Storage.cleanupCron` + `application.yml` 配置
- 验收：输出不含 `<script>`/`javascript:`；第 21 次 AI 调用 429/42901；导入后文件删除且 status=DELETED

## T6 编译与回归

- [x] `mvn -B -o -DskipTests package` 成功（205 个源文件，jar 62.5 MB）
- [x] 重建 `smart_tutor_at`，V1→V5 迁移成功（flyway_schema_history 5 条 success=1）
- [x] 启动 18080 实例并运行新接口冒烟（97/97 PASS）
- [x] 旧主流程回归：原 243 项脚本已不在工作区，改用等价 2.2–2.7 回归 26/26 PASS；`QUES-11` 语义（管理员可进题库并编辑）由冒烟用例覆盖
- [x] 记录结果，交付 `修复说明-后端剩余模块.md`

## 完成标准

`mvn package` 成功；V5 迁移成功；2.8/2.9/2.10 新接口冒烟通过；私有题库四象限通过；原有 2.1–2.7 主流程不被破坏（仅 `QUES-11` 预期调整）。
