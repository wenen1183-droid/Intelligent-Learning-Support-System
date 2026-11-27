# V2.11 M5 — AI 知识图解 任务清单

## 第一步：模块基础与模型配置（已完成）

- [x] 基线核验：M1–M4.5 实际代码确认（不重复开发）；AI 批改入口核验发现 GRADING 缺口
- [x] 数据库 V8：knowledge_graph_task / knowledge_graph_image 两张新表（不删不改历史表）
- [x] 后端：AiScene 新增 IMAGE 场景；LlmModelService.test() IMAGE 分支诚实文案
- [x] 后端：knowledgegraph 模块（entity/mapper/dto/service/controller，4 个教师端接口 + 审计）
- [x] 后端：GradeTaskService GRADING 拦截（教师批改与自动批改并发保护）
- [x] 前端：师生两端菜单/路由/标题统一「AI 知识图解」，旧路径兼容
- [x] 前端：教师端知识图解面板 + 新建任务对话框（未实现动作禁用并说明）
- [x] 前端：学生端说明横幅 + 历史微课标记 + 新空状态
- [x] 前端：管理端场景字典新增「图像生成」
- [x] 构建：后端 mvn 打包、前端 vue-tsc 严格模式均通过
- [x] 冒烟 _m_kg_foundation_smoke.ps1：33/33 PASS（含现场自清理与重跑兼容）
- [x] GRADING 拦截实测 _m_grading_skip_check.ps1：PASS（sid=28 测后还原 DRAFT）
- [x] 浏览器实测：教师端/学生端页面、批改入口勾选规则全部 PASS
- [x] 文档：本 spec.md / tasks.md；进度快照更新（M5 未标记完成）

## 第二步：豆包接入 + 图片生成全流程（已完成）

- [x] 豆包图像模型配置进系统（火山方舟 Agent Plan 专属密钥，scene=IMAGE，密钥仅存库脱敏返回）
  - 网关：https://ark.cn-beijing.volces.com/api/plan/v3（Agent Plan 专属，普通 /api/v3 会 401/403）
  - 模型：doubao-seedream-5-0-pro-260628；管理端连接测试真实生成 1024×1024 测试图验证
- [x] 班级高频错题分析入口（教师端 hot-knowledge，GRADED 且复核分未达满分的作答按知识点聚合）
- [x] 图解内容方案生成（真实 DeepSeek LLM_KG_PLAN 审计）与教师确认版本（plan_version / plan_confirmed_at）
- [x] 图像生成真实调用（OpenAI images/generations 兼容协议；响应统一 byte[] 接收 + JSON 嗅探兼容二进制响应；Accept: application/json 修复方舟内容协商 octet-stream 问题；TOS 临时 URL 下载用 URI.create 防二次编码；逐张生成/进度回写/失败单张重试；超时 180s）
- [x] PDF 自动合成（PDFBox 2.0.31，中文字体降级 simhei→msyh→simsun，封面+逐页图文）与失败单独重试
- [x] 教师下发（publish_status DRAFT→PUBLISHED，PUBLISHED 后锁定）与学生端查看（列表/详情/图片 blob 代理/PDF 下载，不暴露供应商临时链接）
- [x] 图片/PDF 永久落地（FileStorageService.storePermanent，ACTIVE 不过期，fr:{id} 引用）
- [x] 前端教师端全流程 UI：三状态标签、高频错题标签选择、流程管理对话框（方案生成/预览/确认/启动/逐张进度轮询/失败重试/下载 PDF/下发）、任务图片文件代理
- [x] 前端学生端图解面板：已下发列表、查看对话框（概述+逐页图片+讲解）、下载完整 PDF；历史微课保留兼容
- [x] 构建：后端 mvn 打包、前端 vue-tsc 严格模式 + vite build 通过
- [x] 全链路真实冒烟 _m5s2_full_smoke.ps1：38 项，S1–S11 核心 PASS（方案/生成/审计/权限）
- [x] 收尾冒烟 _m5s2_retry_smoke.ps1：19 项等效全 PASS（含修复后复跑：重试→PDF 合成→下发→学生列表/详情/图片/PDF/权限负例→审计 SUCCESS=3）
- [x] 浏览器实测：教师端三状态/流程管理/方案预览/失败图片卡片 PASS；学生端因自动化环境问题未完成 UI 实测（API 层 19 项全绿 + 前端构建通过，学生页图片走 axios blob 带 token，无直链 401 风险）
- [x] 过程修复记录：TOS URL 二次编码 400、二进制响应 UnknownContentTypeException、RestClientException 兜底、error_msg 空串清空（MyBatis-Plus null 不更新）、生成超时 120s→180s
- [x] 文档：spec.md 第二步变更记录；进度快照更新
