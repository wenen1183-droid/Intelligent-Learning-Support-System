# 后端剩余模块实现规格（Spec）

- 版本：V1.0
- 日期：2026-11-01
- 依据：`后端剩余模块修改文档.md`（V1.0）+ `docs/P0B/01-需求规格说明书-修订草案.md`（冲突时以需求规格为准）
- 范围：只做后端；不改前端；不做 2.11 健康检查、`/admin/config`、`/admin/audit/verify`、分页优化、测试框架；不引入 Redis

## 1. 目标

补齐原规格缺失的三块能力，并落地三项安全要求：

1. 私有题库 + 管理员编辑试题（4.9.1）
2. 2.8 学情诊断（4.4.5）
3. 2.9 AIGC 微课（4.4.3）
4. 2.10 AI 审计查询（4.4.6）
5. 安全三项：AI 输出过滤、单用户 AI 限流、docx 临时文件清理（4.9）

## 2. 数据库变更（V5）

新增 `database/V5__question_visibility_and_microcourse_status.sql`：

```sql
ALTER TABLE `question`
  ADD COLUMN `visibility` VARCHAR(16) NOT NULL DEFAULT 'PRIVATE'
    COMMENT 'PRIVATE/PUBLIC' AFTER `created_by`,
  ADD KEY `idx_question_visibility` (`visibility`, `subject`, `status`);

ALTER TABLE `microcourse`
  ADD COLUMN `status` VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
    COMMENT 'ACTIVE/DELETED' AFTER `version`,
  ADD KEY `idx_micro_status` (`status`, `visibility`);
```

- 存量题默认 PRIVATE；存量微课默认 ACTIVE。
- Flyway 从 V4 迁移到 V5，需具备 ALTER 权限的账号启动一次。

## 3. 私有题库 + 管理员编辑

### 3.1 实体/DTO

| 文件 | 改动 |
|---|---|
| `module/question/entity/Question.java` | 新增 `private String visibility;` |
| `module/question/dto/QuestionSaveRequest.java` | 末尾新增 `@Pattern(regexp="PRIVATE|PUBLIC") String visibility` |
| `module/question/dto/QuestionListItem.java` | 末尾新增 `String visibility` |
| `module/question/dto/QuestionDetailResponse.java` | 末尾新增 `String visibility` |
| `module/question/controller/QuestionController.java` | 类级改为 `@PreAuthorize("hasAnyRole('TEACHER','ADMIN')")` |

`QuestionImportController` 保持 `hasRole('TEACHER')` 不变。

### 3.2 QuestionService 规则

新增私有方法 `isAdmin()`、`requireVisibleQuestion(id)`、`requireEditableQuestion(q)`（语义按修改文档 4.2）。

| 方法 | 改动 |
|---|---|
| `create()` | `visibility = request.visibility()==null ? "PRIVATE" : request.visibility()` |
| `page()` | 非管理员追加 `created_by=当前用户 OR visibility='PUBLIC'` |
| `detail()` | 改用 `requireVisibleQuestion` |
| `update()/delete()/review()` | 先 `requireEditableQuestion` |
| `createVariants()` | 源题 `requireEditableQuestion`；变式落库 `visibility='PRIVATE'` |
| `listVariants()` | 先 `requireVisibleQuestion(sourceId)`；非管理员仅返回 `createdBy=本人 OR visibility='PUBLIC'` 的变式 |
| `QuestionImportService.confirm()` | 新题 `visibility='PRIVATE'` |

### 3.3 组卷/布置引用校验

- `PaperService.setQuestions()`：非创建者且 `visibility != 'PUBLIC'` → 42201「试题不是公开题，不能组卷」。
- `AssignmentService.resolveItems()` 的 `questionItems` 分支同样校验 → 42201「试题不是公开题，不能布置作业」。
- 管理员不参与试卷/作业（保持 403）。

### 3.4 验收

教师 A 私有题对教师 B 不可见、不可改；公开题对教师 B 可见但不可改；管理员可见可改；跨教师私有题组卷 422，公开题组卷 200；学生访问 `/questions` 仍 403。

## 4. 2.8 学情诊断

### 4.1 新增文件

- `module/analytics/controller/AnalyticsController.java`（前缀 `/api/v1/analytics`）
- `module/analytics/service/AnalyticsService.java`
- `module/analytics/dto/`：`KnowledgeStatItem`、`ErrorTagStatItem`、`WeakPointItem`、`PrerequisiteGapItem`、`StudentReportResponse`、`ClassReportResponse`、`HotWrongQuestionItem`

### 4.2 接口

| 方法 | 路径 | 权限 |
|---|---|---|
| GET | `/me?subject&startDate&endDate` | 学生本人 |
| GET | `/students/{id}?subject&startDate&endDate` | 学生本人 / 本班教师 |
| GET | `/classes/{id}?subject&startDate&endDate` | 本班教师 |
| GET | `/classes/{id}/weak-points?subject&startDate&endDate` | 本班教师 |
| GET | `/export?classId&subject&startDate&endDate` | 本班教师（CSV） |

- 日期 `@DateTimeFormat(iso=ISO.DATE) LocalDate`；start 00:00:00，end 23:59:59；空则不限。
- 管理员一律 403；教师用 `ClassScopeGuard` 校验班级（含班主任）。
- 学生访问他人报告 → 403。

### 4.3 统计口径（严格按修改文档 5.3）

数据源：`answer_record` + `submission` + `assignment_question` + `question` + `question_knowledge` + `knowledge` + `answer_error_tag` + `error_tag` + `knowledge_prerequisite`。

1. 只取 `answer_record.grade_status='GRADED'`；
2. 提交只取 `submission.status in ('GRADED','REVIEWING')`；
3. 满分取 `assignment_question(assignment_id, question_id).score`，取不到跳过；
4. 有效得分：`review_status='REVIEWED'` 用 `reviewed_score`，否则 `score`；
5. wrong = 有效得分 < 满分；errorRate = wrong/total，BigDecimal scale=4 HALF_UP；
6. weakPoints：errorRate ≥ 0.60，降序，最多 10；
7. prerequisiteGaps：weakPoints 的前置知识点中 errorRate ≥ 0.60；
8. errorTagDistribution：仅 wrong 记录的标签，按 count 降序；
9. recommendedQuestionIds：weakPoints 关联题目中 `review_status='APPROVED' AND status=1`，排除该生已作答，最多 20；
10. advice：规则模板「建议先复习 X，再完成 N 道基础题。」，不调用 LLM；
11. 班级 hotWrongQuestions：按 questionId 聚合 wrong/total，按 wrongCount 降序，最多 20；
12. 批量 `selectList` + Map 聚合，避免 N+1。

### 4.4 CSV 导出

- `Content-Type: text/csv;charset=UTF-8`，内容带 UTF-8 BOM。
- 列：`studentId,studentName,knowledgeName,totalCount,wrongCount,errorRate`。
- 姓名脱敏：首字符 + `***`。
- 只导出本班数据；跨班 403。

## 5. 2.9 AIGC 微课

### 5.1 新增文件

- `module/microcourse/controller/MicrocourseController.java`（`/api/v1/microcourses`）
- `module/microcourse/service/MicrocourseService.java`
- `module/microcourse/dto/`：创建/更新/脚本生成/审核/视频任务/可见性/播放/列表/详情等 DTO
- `Microcourse.java` 增加 `private String status;`（ACTIVE/DELETED）

### 5.2 接口

| 方法 | 路径 | 权限 |
|---|---|---|
| GET | `?page&size&knowledgeId&visibility` | 学生/教师 |
| POST | `/` `{knowledgeId,title}` | 教师 |
| GET | `/{id}` | 可见学生/教师（学生不含脚本全文） |
| PUT | `/{id}` `{title,visibility}` | 创建教师 |
| DELETE | `/{id}` | 创建教师（软删 status=DELETED） |
| POST | `/{id}/script/generate` | 创建教师 |
| POST | `/{id}/script/review` | 创建教师 |
| POST | `/{id}/video-tasks` | 创建教师（202） |
| GET | `/{id}/video-tasks/{taskId}` | 创建教师 |
| PUT | `/{id}/visibility` | 创建教师 |
| GET | `/{id}/play` | 可见学生/教师 |

### 5.3 规则

- 可见性：PUBLIC 所有登录用户；PRIVATE 仅创建教师及其所教班级的学生（class_member 同班）；管理员 403。
- 教师列表 = 自己创建 + PUBLIC；学生列表 = PUBLIC + 自己班级教师的 PRIVATE；查询一律 `status='ACTIVE'`。
- 学生详情不返回 `scriptContent`；教师 owner 返回。
- 脚本生成：知识点须存在且 status=1；调 `AiGateway.generateMicrocourseScript(name, coreContent, textbookVersion)`；保存内容并置 `PENDING_REVIEW`。
- 审核：仅 PENDING_REVIEW 可审；APPROVE→APPROVED、REJECT→REJECTED，写 reviewedBy/reviewedAt；重复审核 40901。
- 视频任务：脚本未 APPROVED → 42201；新建 `microcourse_task`（PENDING、provider、requestId、retryCount=已有任务数）；submit 返回 RUNNING→任务 RUNNING + 微课 GENERATING；SUCCESS→回填 videoUrl + SUCCESS；异常/FAILED→任务 FAILED、微课 FAILED、errorMsg 脱敏，仍返回 202 与 taskId。
- 查询任务：PENDING/RUNNING 时调 `queryVideoTask` 更新，SUCCESS 回填 URL/progress=100。
- 播放：仅 `videoStatus='SUCCESS'` 且 `videoUrl` 非空返回 `{playUrl,expiresAt}`（30 分钟），否则 40901。

## 6. 2.10 AI 审计查询

新增 `module/audit/controller/AdminAuditController.java`：`/api/v1/admin/audit`，类级 `@PreAuthorize("hasRole('ADMIN')")`。

| 方法 | 路径 | 参数 |
|---|---|---|
| GET | `/ai` | page,size,userId,callType,status,startDate,endDate → PageResult<AiAuditLogView> |
| GET | `/web` | page,size,userId,operationType,startDate,endDate → PageResult<WebOperationLogView> |
| GET | `/trace` | requestId → {webLog, aiLogs[]}；都为空 404 |

- size≤100；返回字段按修改文档 7 节；不返回密码/JWT/连接串。
- 学生/教师访问 403。

## 7. 安全三项

### 7.1 AI 输出过滤

`ai/guard/AiOutputFilter.filter()` 在 `MaskUtils.mask` 之后依次：
去 `<script>...</script>` → 去所有标签 → 转义 `& < >` → `javascript:` 替换为 `javascript&#58;`；最后仍追加 `[DEMO-MODE]`。不改 JSON 结构。

### 7.2 单用户 AI 限流

新增 `security/ratelimit/AiRateLimitGuard.java`：key=用户ID，60 秒滑动窗口，阈值 `app.security.rate-limit.ai-per-minute`（默认 20），超限 42901。调用点：`ChatService.send()`、`QuestionService.createVariants()`、`MicrocourseService.generateScript()`。

### 7.3 docx 临时文件清理

- `SmartStudyApplication` 加 `@EnableScheduling`（若未加）。
- 新增 `infra/storage/FileCleanupJob.java`：`@Scheduled(cron="${app.storage.cleanup-cron:0 0 3 * * *}")`，清理 `file_record.status='TEMP' AND expire_at < now`，删磁盘文件并置 DELETED。
- `FileStorageService.deleteQuietly(FileRecord)`。
- `QuestionImportService.upload()` 解析完成后（成功/失败）调用 `deleteQuietly(record)`；解析结果 JSON 保留。
- `AppProperties.Storage` 增加 `cleanupCron`，`application.yml` 增加默认值。

## 8. 验证方案

1. 编译：`mvn -B -o -DskipTests package`（cwd=backend）。
2. 重建隔离库 `smart_tutor_at`，用 root 启动一次完成 V1→V5 迁移。
3. 18080 隔离实例（`APP_DEMO_MODE=true`、`AI_MODE=mock`）。
4. 冒烟覆盖：私有题库四象限 + 组卷校验；学情 5 个接口与 CSV；微课全状态机与可见性；审计 3 个接口；AI 输出过滤；限流第 21 次 429；docx 导入后文件物理删除 + `file_record.status='DELETED'`。
5. 现有 243 项回归：仅将 `QUES-11` 预期由 403 改为 200（管理员可进题库），其余不改断言。
6. 交付 `修复说明-后端剩余模块.md`（逐项文件、接口、验收结果）。

## 9. 决策记录（对应修改文档第 10 节）

- 私有微课按「创建教师所教班级的学生」实现，不新增授权表。
- 学情建议先用规则模板，不调用 LLM。
- 系统配置、审计哈希链校验接口本轮不做。
- 管理员可编辑任意试题，`QUES-11` 预期随之调整。

## 10. 风险

- `question.visibility` 上线后，旧测试中跨教师共享私有题用例会失败，属预期；不为兼容旧用例放开私有题。
- Flyway 需 root 或具备 ALTER 权限账号执行 V5。
