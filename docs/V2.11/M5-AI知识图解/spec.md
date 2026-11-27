# V2.11 M5 — AI 知识图解 规格（需求变更版）

## 需求变更说明（用户 2026-11-04 确认）

原 M5「AIGC 微课增强」变更为 M5「AI 知识图解」，停止微课视频生成功能开发。变更后业务流程：

> 班级高频错题 → 教师选择知识点 → 生成图解内容方案 → 教师确认 → 生成图解图片 → 自动合成 PDF → 教师预览并下发 → 学生查看

原则：未实现的动作必须明确显示不可用及原因，不得伪造生成结果；历史微课记录及资源全部保留（不删表、不清数据），旧链接兼容，历史视频明确标记为「历史微课」，不得当作新生成的知识图解。

## 本步（第一步）范围：模块基础与模型配置

### 数据库（V8 迁移）

- `database/V8__knowledge_graph_foundation.sql`：
  - 新表 `knowledge_graph_task`：id / class_id / teacher_id / title / knowledge_ids / source_answer_ids（来源高频错题）/ content_model_id / image_model_id / content_plan / plan_version / plan_confirmed_at / planned_image_count / done_image_count / status（PLANNING→PLANNED→GENERATING→PARTIAL/COMPLETED/FAILED）/ error_msg / pdf_url / publish_status（DRAFT/PUBLISHED）
  - 新表 `knowledge_graph_image`：id / task_id / seq / status（PENDING/RUNNING/DONE/FAILED）/ prompt / image_url / error_msg（支持「正在生成第 X 张，共 N 张」逐张进度、刷新恢复、失败重试）
  - 不修改、不删除 microcourse / microcourse_task 等任何历史表

### 后端新增（module/knowledgegraph）

- `GET /api/v1/teacher/knowledge-graphs/status`：模块状态（内容规划模型是否可用、图像模型是否已配置、imageGenerationReady、blockedReason）。未配置图像模型时 blockedReason 固定为「请联系管理员配置图像生成模型」。
- `POST /api/v1/teacher/knowledge-graphs`：创建图解任务（PLANNING，images 恒空，不写入任何虚假结果）。校验：任教班级、知识点有效、内容模型必须为启用且非 IMAGE/VIDEO 场景、图像模型必须为启用且 scene=IMAGE。
- `GET /api/v1/teacher/knowledge-graphs/tasks` / `GET /api/v1/teacher/knowledge-graphs/tasks/{id}`：教师本人任务的分页与详情（含 className/knowledgeNames/模型名称，密钥一律不返回）。
- 全部端点 @PreAuthorize("hasRole('TEACHER')")，写操作带 @WebOperation 审计（KNOWLEDGE_GRAPH_CREATE）。

### 后端修改（图像模型配置能力，最小兼容扩展）

- `AiScene`：新增 `IMAGE("IMAGE")` 场景（图像生成协议与文本对话不同，需真实图像接口适配，不得把文本对话接口当图像生成接口）。
- `LlmModelService`：options(scene=IMAGE) 天然支持；test() 对 IMAGE 场景成功时诚实说明「接口连通正常（文本协议探测）；图像生成能力尚未验证，将在图片生成流程中实际调用验证」——文本连接成功不宣称图像生成可用。
- `LlmModelTestResponse`：新增 success(durationMs, modelName, message) 重载。
- `GradeTaskService.create()`：新增 GRADING 状态拦截（「自动批改进行中，请稍后再试」）——AI 批改入口核验发现的缺口，防止教师批改与自动批改并发冲突。

### 前端修改

- 菜单/路由/页面标题：师生两端「微课学习/微课管理」统一更名为「AI 知识图解」（保留原路径 /microcourses 做旧链接兼容）。
- 教师 `MicrocoursesView.vue`：新增知识图解面板（流程说明、配置状态行、未配置图像模型警告、任务表格含「新建图解任务」对话框：班级/标题/知识点多选/内容规划模型/图像模型）；「生成方案/生成图片」按钮禁用并 tooltip 说明「内容方案与图片生成流程将在下一步开发」。原微课列表改为「历史微课」区块，标题列加「历史微课」标记。
- 学生 `MicrocoursesView.vue`：顶部说明横幅（教师下发后展示 + 历史微课资源说明）、「历史微课」小节与标记、空状态「暂无知识图解内容；教师下发后将在此显示」。
- 管理端 `ConfigView.vue`：场景字典新增「图像生成（IMAGE）」。

### 明确不在本步范围（下一步开发）

- 班级高频错题分析入口、内容方案生成、图片生成真实调用、PDF 自动合成、教师下发/学生查看、逐张进度可视化、失败重试。

## 测试（本步）

- 后端 mvn 打包、前端 vue-tsc 严格模式构建通过
- `backend/_m_kg_foundation_smoke.ps1`：33/33 PASS（V8 迁移与历史数据保留、任务创建/校验/权限、密钥脱敏、IMAGE 能力区分、未配置真实提示、删除清理、历史微课旧链接、DRAFT 不可批改）
- `backend/_m_grading_skip_check.ps1`：GRADING 提交被教师批改任务拒绝（实测 skip reason，测试后还原 DRAFT）
- 浏览器实测：教师端旧链接 /teacher/microcourses 页面与菜单名称一致、未配置图像模型真实提示、历史微课标记；学生端菜单/标题/横幅/空状态；作业提交列表「作答中」行勾选框禁用、批量按钮未选禁用/选中显示数量
- 真实模型调用：本步无（内容方案与图片生成下一步开发，未伪造任何 AI 结果）

## 阻塞项（外部配置）

- 图像生成需管理员在「大模型配置」新增 scene=IMAGE 的真实图像生成服务（供应商协议、接口地址、模型标识、API Key）。当前仅接入 DeepSeek 文本模型，可用于内容规划，不构成图像生成能力。

---

## 第二步变更记录（豆包接入 + 图片生成全流程，已完成）

### 图像服务接入（火山方舟 Agent Plan）

- 密钥为 Agent Plan 专属 API Key（ark- 前缀），**必须走专属网关 `/api/plan/v3`**（普通 `/api/v3` 返回 401 AuthenticationError / 403 AccountOverdueError，与密钥本身无关）
- 网关地址：`https://ark.cn-beijing.volces.com/api/plan/v3`；模型 `doubao-seedream-5-0-pro-260628`；协议 OpenAI images/generations 兼容（{model, prompt, size, response_format:"url", n:1}）
- 密钥仅存 `llm_model.api_key`（经管理接口写入），前端仅见脱敏值；plan 网关无 /models 列表端点，模型名手工配置
- 管理端连接测试（IMAGE 场景）：真实生成一张 1024×1024 测试图验证图像能力（非文本协议探测）

### 后端新增

- `ImageGenerationClient`（ai/provider/image）：OpenAI images 兼容真实客户端。关键实现决策：
  - **Accept: application/json 必须显式设置**——Java HttpURLConnection 默认 Accept（text/html, image/gif…）会触发方舟内容协商返回 `application/octet-stream` 二进制流，导致 RestClient 抛 UnknownContentTypeException
  - 响应统一 `byte[]` 接收 + JSON 嗅探（首字符 `{`/`[`）：兼容上游直接返回二进制图片的异常场景
  - TOS 临时 URL 下载用 `URI.create()` 传 URI 对象：`uri(String)` 会做 URI 模板展开对已编码签名 URL 二次编码（%2F→%252F）→ 对象存储 400
  - 上游错误（error.code/message）如实透传（如 ModelNotOpen / AccountOverdueError 原文落库）
- `KnowledgeGraphGenerationRunner`：`@Async("knowledgeGraphExecutor")` 单并发串行逐张；DONE 跳过（断点续跑）；每张独立落库（RUNNING→DONE/FAILED）+ done_image_count 回写（「正在生成第 X 张共 N 张」）；全成 → PDF 合成 → COMPLETED，有失败 → PARTIAL（单张重试入口）
- `KnowledgeGraphPdfService`：PDFBox 2.0.31 合成（封面 + 每图一页：页标题/居中图/讲解换行）；中文字体 simhei→msyh→simsun 降级
- 教师端 8 个新接口（hot-knowledge / plan / plan/confirm / generate / images/{id}/retry / pdf/retry / publish / images/{id}/file / tasks/{id}/pdf）；学生端 4 个接口（列表/详情/图片/文件代理/PDF）；全部 @PreAuthorize + ClassScopeGuard/属主/本班校验
- `AiGateway.generateKnowledgeGraphPlan`：真实 DeepSeek 调用（模板 prompts/kgplan.*.txt，严格 JSON 输出），审计 LLM_KG_PLAN / IMAGE_GENERATE
- 文件落地：`FileStorageService.storePermanent`（ACTIVE 不过期）+ `fr:{fileRecordId}` 引用 + 代理下载（供应商临时 URL 与密钥不暴露前端）

### 前端新增

- 教师端：三状态标签（内容规划/图像生成/流程就绪）、创建对话框高频错题标签（错误次数、点选知识点）、「流程管理」对话框（方案生成→预览→确认→启动生成→逐张卡片进度 3s 轮询→失败单张重试→下载 PDF→下发）
- 学生端：知识图解面板（已下发列表/查看对话框概述+逐页图片+讲解/下载 PDF）；图片经 axios blob 带 token 下载转 objectURL（img 直链无 Authorization 头会 401）；历史微课保留下方兼容

### 过程修复（真实问题）

1. TOS URL 二次编码 400（URI.create 修复）
2. 方舟 octet-stream 内容协商（Accept 头修复 + byte[] 嗅探）
3. RestClientException 兜底（连接重置等不再 500）
4. MyBatis-Plus updateById 不更新 null 字段——error_msg 清空改空串（成功后旧错误残留）
5. 复杂教学图生成可超 120s，超时 120→180s（实测 33s/55s/121s 波动）

### 测试（第二步）

- 构建：后端 mvn 打包、前端 vue-tsc 严格 + vite build 通过
- 全链路真实冒烟 `_m5s2_full_smoke.ps1`（38 项）：S1–S11 核心链路 PASS（登录/状态/高频错题/创建/未确认拦截/方案生成/确认/启动/审计/权限负例）
- 收尾冒烟 `_m5s2_retry_smoke.ps1`（19 项）：重试→COMPLETED→PDF 魔数→下发→学生列表/详情/图片/PDF→权限负例→审计 SUCCESS 全 PASS（任务 id=7 真实数据：3 张教学图 + 267KB PDF）
- 管理端连接测试：真实生成 84KB 测试图 PASS
- 浏览器实测：教师端全流程 UI PASS；学生端 UI 因自动化环境问题未完成实测，API 层 19 项全绿 + 前端构建通过补强验证

