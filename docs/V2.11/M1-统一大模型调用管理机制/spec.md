# M1 规格说明书：统一大模型调用管理机制（V2.11）

> 状态：待用户批准。批准后按 tasks.md 顺序执行。

## 1. 环境基线（已核实）

| 项 | 结论 |
| --- | --- |
| 实际数据库 | `smart_tutor_at`（Flyway V1–V5 全部成功；数据：28 条审计、3 个会话、8 道题） |
| 废弃数据库 | `smart_tutor`（V4 失败记录、缺 V5 列），**不触碰** |
| 应用账号权限 | 对 `smart_tutor_at` 有 ALL PRIVILEGES → **V6 建表可由 Flyway 启动时自动执行**，无需手工建表 |
| 启动方式 | 从 backend 目录用 `java -jar` 启动，**必须显式覆盖 DB_URL 指向 smart_tutor_at**（backend/.env 中的 DB_URL 仍指向废弃库，不改 .env，启动命令显式传参） |
| 当前后端/前端 | 均未运行（8080/5173 空闲） |
| 开工备份 | 已完成：`D:\project_backup\smartstudy\smartstudy_20261103_025149`（192.7 MB） |

## 2. 目标

建立统一的大模型调用管理机制（六项需求之第六项，也是 M2–M6 的基础）：

1. `llm_model` 配置表：模型的增删改、启停、默认设置、连接测试（管理员）。
2. 统一路由：AI 调用按「显式指定 modelId → 场景匹配 → 全局默认 → Mock 回退」解析模型。
3. 新增 OpenAI 兼容真实 Provider（后端 HTTP 调用，API Key 只存后端、只以脱敏形式返回前端）。
4. 落地 `app.ai.max-retries` 重试配置。
5. 完整保留现有机制：Mock Provider、输入护栏、输出过滤、AI 限流、审计哈希链。

## 3. 数据库变更（V6 迁移）

新增 `database/V6__llm_model_config.sql`：

```sql
CREATE TABLE `llm_model` (
  `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`       VARCHAR(64)  NOT NULL COMMENT '模型显示名(唯一)',
  `provider`   VARCHAR(32)  NOT NULL DEFAULT 'openai-compatible' COMMENT '供应商标识',
  `base_url`   VARCHAR(255) NOT NULL COMMENT 'OpenAI兼容接口地址,如 https://api.x.com/v1',
  `api_key`    VARCHAR(512) NOT NULL COMMENT '密钥,仅后端存储,返回前端时脱敏',
  `model_id`   VARCHAR(128) NOT NULL COMMENT '实际模型标识,如 glm-4.6 / deepseek-chat',
  `scene`      VARCHAR(32)  NOT NULL DEFAULT 'GENERAL' COMMENT 'CHAT/GRADE/VARIANT/SCRIPT/VIDEO/GENERAL',
  `enabled`    TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '1启用/0停用',
  `is_default` TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '全局默认,全表至多一条为1',
  `remark`     VARCHAR(255) NULL COMMENT '备注',
  `created_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_llm_model_name` (`name`),
  KEY `idx_llm_model_scene` (`scene`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='大模型配置(V2.11 M1,管理员维护)';
```

- 仅新建表，不改任何现有表，不动任何现有数据。
- 由 Flyway 在后端启动时对 `smart_tutor_at` 自动执行（应用账号有该库全量权限，已验证）。

## 4. 模型路由规则（核心决策）

`LlmModelRouter.resolve(scene, modelId)`：

1. **显式指定 modelId**（来自前端选择器，M4/M5/M6 传入）：模型必须存在（否则 40401）且启用（否则 42201「模型已停用」）。
2. **场景匹配**：`scene` 相同且启用的模型中，`is_default=1` 优先，其次 `id` 最小。
3. **全局默认**：任意 `enabled=1 且 is_default=1` 的模型。
4. **回退**：未命中任何规则 → 使用现有 Mock Provider（`app.ai.mode=mock` 时的行为与现在完全一致）。

场景映射：chat→CHAT、批改→GRADE、变式出题→VARIANT、微课脚本→SCRIPT、视频→VIDEO、GENERAL=通用。

## 5. API 设计

### 管理员接口（`/api/v1/admin/llm-models`，全部 `@PreAuthorize("hasRole('ADMIN')")` + `@WebOperation` 审计）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/admin/llm-models` | 列表（api_key 脱敏返回，如 `sk-****abcd`） |
| POST | `/api/v1/admin/llm-models` | 新增（name/baseUrl/apiKey/modelId 必填，scene 枚举校验，name 唯一 40901） |
| PUT | `/api/v1/admin/llm-models/{id}` | 编辑（api_key 留空=保留原值） |
| DELETE | `/api/v1/admin/llm-models/{id}` | 删除 |
| PUT | `/api/v1/admin/llm-models/{id}/enabled` | 启停，body `{"enabled": true/false}` |
| PUT | `/api/v1/admin/llm-models/{id}/default` | 设为全局默认（事务内清除其他行的 is_default） |
| POST | `/api/v1/admin/llm-models/{id}/test` | 连接测试：后端向 base_url 真实发起最小对话请求，返回 `{success, latencyMs, message, modelName}`；失败时如实返回真实失败原因，**不伪装成功** |

### 通用接口（登录用户，供 M4/M5/M6 的模型选择器）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/llm-models/options?scene=CHAT` | 启用中的模型 `{id, name, modelId, scene}` 列表，**不含任何密钥字段** |

## 6. 代码变更清单

### 新增（13 个文件）

| 文件 | 职责 |
| --- | --- |
| `database/V6__llm_model_config.sql` | 建表 |
| `ai/gateway/AiScene.java` | 场景枚举（CHAT/GRADE/VARIANT/SCRIPT/VIDEO/GENERAL） |
| `ai/gateway/LlmModelRouter.java` | 路由解析（第 4 节规则） |
| `ai/provider/llm/OpenAiCompatibleClient.java` | OpenAI 兼容 HTTP 客户端（Spring RestClient，连接/读超时=app.ai.timeout-seconds；解析 choices[0].message.content；非 2xx 抛出含状态码的异常供重试判断） |
| `module/llmmodel/entity/LlmModel.java` | MyBatis-Plus 实体 |
| `module/llmmodel/mapper/LlmModelMapper.java` | BaseMapper |
| `module/llmmodel/dto/LlmModelSaveRequest.java` | 新增/编辑请求（jakarta 校验） |
| `module/llmmodel/dto/LlmModelView.java` | 列表视图（脱敏） |
| `module/llmmodel/dto/LlmModelEnabledRequest.java` | 启停请求 |
| `module/llmmodel/dto/LlmModelTestResponse.java` | 连接测试结果 |
| `module/llmmodel/dto/LlmModelOption.java` | 选择器选项（无密钥） |
| `module/llmmodel/service/LlmModelService.java` | CRUD/启停/默认/连接测试/脱敏 |
| `module/llmmodel/controller/AdminLlmModelController.java` + `LlmModelController.java` | 管理接口 + 通用 options 接口 |

### 修改（3 个文件）

| 文件 | 变更 |
| --- | --- |
| `ai/gateway/AiGateway.java` | 新增带 `Long modelId` 参数的方法重载；旧 6 个方法改为 default 委托（modelId=null），**现有调用点零改动** |
| `ai/gateway/AiGatewayImpl.java` | 注入 LlmModelRouter + OpenAiCompatibleClient；invokeLlm 按第 4 节路由：命中配置模型 → 真实 HTTP 调用（重试 `max-retries` 次，4xx 不重试）+ 审计 provider=model行.provider、modelName=model行.modelId；未命中 → 走原 LlmProvider Bean（行为不变） |
| `ai/gateway/AiCallType.java` | 新增 `LLM_TEST("LLM_TEST")` 枚举值（连接测试也进审计哈希链） |

### 明确不改

- `LlmProvider` / `MockLlmProvider` / `LlmRequest` / `LlmResponse`（接口与现有 record 保持原样，Mock 路径零风险）
- AiInputGuard / AiOutputFilter / AiRateLimitGuard / AiAuditService / PromptTemplateService
- 所有现有 Controller / Service（ChatService 等调用点不改）
- `application.yml` / `.env`（`app.ai.llm.*` 保留为 Mock 回退说明，不删）

## 7. 安全与合规要点

1. API Key 仅存 `llm_model.api_key`，任何接口不返回明文；列表返回脱敏形式（前 2 + `****` + 后 4，长度≤8 全遮蔽）。
2. 连接测试由后端发起，Key 不出后端；失败消息经过脱敏（复用 MaskUtils，且不包含 Key 字符串）。
3. 管理接口仅 ADMIN；options 接口需登录但不含敏感数据。
4. 审计：连接测试以 `LLM_TEST` 类型写入 ai_audit_log（含哈希链）；真实模型调用记录真实 provider/model 名。
5. 重试仅针对超时/IO/5xx；4xx（认证、参数错误）立即失败，避免无效重试。

## 8. 测试与验收方案

1. **编译**：`mvn package` 通过。
2. **迁移**：启动后端（DB_URL 显式指向 smart_tutor_at），验证 V6 自动执行、`llm_model` 表存在、flyway_schema_history 新增成功记录。
3. **管理接口冒烟**（管理员登录）：
   - 新增模型（name=`测试模型`，base_url=`https://api.invalid.example/v1`，api_key=`sk-test`，model_id=`test-model`，scene=CHAT）→ 200；
   - 列表返回脱敏 Key；编辑（Key 留空）保留原值；启停生效；设默认后其他行 is_default 清零；
   - name 重复 → 40901；参数缺失 → 40001；非 ADMIN 访问 → 40301；未登录 → 40101。
4. **连接测试（真实请求验证）**：
   - 对 `https://api.invalid.example/v1` 测试 → 返回 `success=false` + 真实失败原因（DNS 失败），不伪装成功；
   - **若您能提供真实的 OpenAI 兼容端点 + API Key（如智谱/DeepSeek）**，将追加一次真实连通验证并保留该配置供 M6 使用（可选，见待确认问题）。
5. **Mock 回退回归**：删除测试模型后（或未配置任何模型时），学生端发送聊天消息 → 仍走 Mock、返回 [DEMO-MODE] 演示回复，行为与改造前完全一致；ai_audit_log 正常记录。
6. **路由验证**：配置一个 scene=CHAT 的启用模型后，学生聊天审计记录中 provider/model_name 变为该真实模型标识（在无真实 Key 情况下调用失败进入 FAILED 审计，同样证明路由生效）。

## 9. 待确认问题

1. **是否提供真实 API**：您是否有可用的大模型 API（OpenAI 兼容端点 + Key，如智谱 glm-4.6、DeepSeek 等）？如有，M1 冒烟将做真实连通验证，并为 M6 学生助手直连做准备；如暂无，M1 只验证机制正确性（真实发起请求、如实返回失败），后续在管理员页面配置即可。
2. 其余设计均沿用已确认的 V2.11 方案，无需求变更。

## 10. 风险与回滚

- 风险最低的模块：不改任何现有表、不改任何现有调用点、Mock 回退路径零变更。
- 回滚：恢复开工备份 `smartstudy_20261103_025149`；数据库侧如需回滚仅删除 `llm_model` 表与 flyway V6 记录（不影响任何其他数据）。
