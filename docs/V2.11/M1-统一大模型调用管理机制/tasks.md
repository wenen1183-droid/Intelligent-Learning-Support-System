# M1 任务清单：统一大模型调用管理机制

> 依据：spec.md（同目录）。按序执行，每步完成即勾选。

## T1 数据库迁移
- [x] T1.1 编写 `database/V6__llm_model_config.sql`（见 spec 第 3 节建表语句）
- [x] T1.2 V6 由 Flyway 对 smart_tutor_at 自动执行（T5.2 已验证）

## T2 AI 层核心
- [x] T2.1 新增 `ai/gateway/AiScene.java` 场景枚举
- [x] T2.2 新增 `ai/gateway/LlmModelRouter.java`（resolve(scene, modelId)）
- [x] T2.3 新增 `ai/provider/llm/OpenAiCompatibleClient.java`（RestClient + 超时 + OpenAI chat/completions 协议）
- [x] T2.4 修改 `ai/gateway/AiCallType.java`：新增 LLM_TEST
- [x] T2.5 修改 `ai/gateway/AiGateway.java`：新增 modelId 重载，旧方法转 default
- [x] T2.6 修改 `ai/gateway/AiGatewayImpl.java`：路由 + 真实调用 + 重试 + 审计
- [x] T2.7 修改 `ai/guard/AiOutputFilter.java`：新增 filter(output, appendDemoTag) 重载（真实输出不误标 DEMO）

## T3 llmmodel 模块
- [x] T3.1 entity `LlmModel.java` + mapper `LlmModelMapper.java`
- [x] T3.2 dto：SaveRequest / View（脱敏）/ EnabledRequest / TestResponse / Option
- [x] T3.3 service `LlmModelService.java`：list/create/update/delete/enable/setDefault/test/options
- [x] T3.4 controller：`AdminLlmModelController.java`（7 个管理端点 + @WebOperation）、`LlmModelController.java`（options）

## T4 构建与静态检查
- [x] T4.1 `mvn -o package -DskipTests` 编译通过（jar 68.9 MB）
- [x] T4.2 旧调用点零改动确认（AiGateway 旧签名转 default 方法，ChatService/GradingService/QuestionService/MicrocourseService 未改动）

## T5 启动与迁移验证
- [x] T5.1 backend 目录启动 fat jar（DB_URL 显式指向 smart_tutor_at）
- [x] T5.2 V6 自动执行、llm_model 表已建（flyway_schema_history rank 4 = V6 success）

## T6 接口冒烟（_m1_smoke.ps1，36 项）
- [x] T6.1 未登录访问管理接口 → 401；教师(非 ADMIN) → 403/40301
- [x] T6.2 新增模型 → 200；列表 Key 脱敏；name 重复 → 40901；供应商/场景/baseUrl 非法 → 42201；缺名称 → 40001
- [x] T6.3 编辑（Key 留空保留原值）、启停、设默认（其余行清零）、删除
- [x] T6.4 连接测试：对无效地址 → success=false + 真实原因（DNS 失败）；LLM_TEST 审计落库
- [x] T6.5 options 接口：学生登录按 scene 过滤、停用模型不出现、无密钥字段
- [x] T6.6 Mock 回退回归：无模型时学生聊天 → [DEMO-MODE] 演示回复 + LLM_CHAT mock SUCCESS 审计
- [x] T6.7 路由验证：scene=CHAT 模型启用后聊天审计 provider=openai-compatible、FAILED 50201（真实发起请求）
- [x] T6.8 用户未提供真实 API → 暂缺真实连通验证（机制已验证：真实请求、如实失败）

## T7 收尾
- [x] T7.1 冒烟测试数据已清理（m1_ 账号/会话/成员关系、llm_model 测试行；审计记录按设计保留——append-only）
- [x] T7.2 向用户报告：修改内容 / 文件清单 / 测试结果
- [x] T7.3 备份收工点（D:\scripts\backup.ps1）

## 结果
**冒烟测试 36 PASS / 0 FAIL**（2026-11-03，第三轮全绿；前两轮失败均为测试脚本自身问题：PS 5.1 响应体需按 UTF-8 读流、会话创建返回 201/data.sessionId、401 响应体为空，与后端代码无关）
