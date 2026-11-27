# 智能助学系统（Intelligent Learning Support System）

基于大模型的智能助学平台：教师侧完成**智能出题、组卷、作业批改**，学生侧获得**AI 学习助手、知识图解、错题复盘**，平台侧提供**权限、审计与 AI 安全护栏**。

## 功能模块

| 模块 | 后端包 | 主要页面 |
|---|---|---|
| 智能出题 / 题库 | `module.question`、`module.paper` | `QuestionBankView`、`QuestionImportView`、`PapersView`、`PaperDetailView` |
| 作业与批改 | `module.assignment`、`module.grading` | `AssignmentsView`、`AssignmentDetailView`、`GradeTaskDrawer` |
| AI 学习助手 | `module.chat`、`ai/*` | `ChatView` |
| 知识图解 | `module.knowledge`、`module.knowledgegraph` | `KnowledgeView` |
| 微课 | `module.microcourse` | `MicrocoursesView` |
| 错题与学情分析 | `module.analytics` | `WrongQuestionsView`、`AnalyticsView`、`ReportView` |
| 用户 / 班级 | `module.user`、`module.schoolclass` | `UsersView`、`ClassesView` |
| 平台管理 | `module.auth`、`module.llmmodel`、`module.audit` | `LoginView`、`ConfigView`、`AuditView`、`PasswordView` |

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 21 · Spring Boot 3.3.5 · MyBatis-Plus 3.5.9 · MySQL 8 · JJWT 0.12 · SpringDoc 2.6 · Apache POI |
| 前端 | Vue 3.5 · TypeScript 5.7 · Vite 6 · Element Plus 2.9 · Pinia · Vue Router · Axios |
| 数据库 | MySQL 8，`database/` 下按版本号顺序执行的迁移脚本 |

## 目录结构

```
backend/
  pom.xml
  src/main/java/com/zhuxue/smartstudy/
    ai/           大模型接入层：gateway(网关) guard(护栏) prompt(提示词) provider(厂商适配)
    audit/        审计：Web 操作日志切面、AI 调用审计
    common/       通用返回体、异常、常量
    infra/        基础设施：配置、拦截器
    module/       业务模块（15 个子包，见上表）
    security/     JWT 鉴权、CSRF 防护、输入净化、出站 URL 校验、限流
  src/main/resources/application.yml / application-dev.yml / application-prod.yml
frontend/
  src/api/        按模块划分的接口封装（request.ts 为 Axios 实例）
  src/views/      页面（按角色分目录）
  src/components/ src/stores/ src/router/ src/utils/ src/types/
database/         00_prepare_database.sql + V1 ~ V11 迁移脚本
docs/             P0A(设计) / P0B(需求) / V2.11(模块 spec 与 tasks) / notes(开发记录)
```

## 架构要点

- **AI 接入统一收口**：所有模型调用经 `ai/gateway`，按 `ai/provider` 适配不同厂商；提示词集中在 `ai/prompt`，便于统一管控。
- **AI 安全护栏**：`ai/guard` 负责内容与调用边界的校验，配合 `OutboundUrlGuard` 防止 SSRF、`AiRateLimitGuard` 限制调用频率。
- **认证与防护**：`JwtAuthenticationFilter` 解析令牌，`CsrfTokenFilter` 防 CSRF，`InputSanitizer` 做输入净化，`SensitiveActionRateLimitGuard` 对敏感操作限流。
- **全链路审计**：`WebOperationLogAspect` 记录后台操作，`AiAuditService` 记录每次 AI 调用，可在 `AuditView` 查看。
- **敏感配置外置**：数据库口令、JWT 密钥、模型 API Key 全部通过环境变量注入，代码库中不含任何明文凭据。

## 快速开始

### 1. 初始化数据库

按文件名顺序执行 `database/` 下的脚本：

```
00_prepare_database.sql
V1__init_schema.sql
V2__seed_data.sql
...（依次执行到 V11）
```

### 2. 启动后端

```bash
cd backend
cp .env.example .env     # 填写数据库口令、JWT 密钥、模型 API Key
mvn spring-boot:run
```

Windows 下也可直接双击 `backend/启动后端.cmd`。

### 3. 启动前端

```bash
cd frontend
npm install
npm run dev
```

## 配置说明

所有敏感配置通过环境变量注入，变量清单见 `backend/.env.example`。
**请勿提交 `.env` 文件**（已在 `.gitignore` 中排除）。

## 文档索引

- `docs/P0A/` — ER 设计、数据字典、接口清单、安全测试清单
- `docs/P0B/` — 需求规格说明书、需求变更记录、需求追踪矩阵
- `docs/V2.11/` — 各迭代模块的 spec 与任务拆解
- `docs/notes/` — 开发过程记录（修复说明、测试结果、进度快照）

## 说明

本项目为课程 / 竞赛作品，代码仅供学习交流。
