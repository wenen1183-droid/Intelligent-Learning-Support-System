package com.zhuxue.smartstudy.module.llmmodel.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.ai.gateway.AiCallType;
import com.zhuxue.smartstudy.ai.gateway.AiScene;
import com.zhuxue.smartstudy.ai.provider.image.ImageGenerationClient;
import com.zhuxue.smartstudy.ai.provider.llm.LlmMessage;
import com.zhuxue.smartstudy.ai.provider.llm.LlmResponse;
import com.zhuxue.smartstudy.ai.provider.llm.OpenAiCompatibleClient;
import com.zhuxue.smartstudy.audit.service.AiAuditService;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.config.AppProperties;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelOption;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelSaveRequest;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelTestResponse;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelView;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * 大模型配置管理（V2.11 M1）：CRUD / 启停 / 全局默认 / 连接测试。
 * <p>
 * 安全约束：api_key 仅存后端、仅以脱敏形式返回；连接测试由后端真实发起请求，
 * 失败时如实返回原因，不伪装成功；测试调用计入 ai_audit_log（LLM_TEST）。
 */
@Service
public class LlmModelService {

    /** M1 唯一支持的供应商标识 */
    private static final String SUPPORTED_PROVIDER = "openai-compatible";
    /** 连接测试超时上限（秒），避免管理员长时间等待 */
    private static final int TEST_TIMEOUT_CAP_SECONDS = 10;
    /** 图像生成连接测试超时上限（秒）：图像生成耗时显著高于文本 */
    private static final int IMAGE_TEST_TIMEOUT_CAP_SECONDS = 120;
    /** 连接测试使用的最小请求 */
    private static final List<LlmMessage> TEST_MESSAGES =
            List.of(LlmMessage.user("连接测试：请回复 OK"));
    /** 图像生成连接测试提示词（生成一张最小图验证真实图像能力） */
    private static final String IMAGE_TEST_PROMPT = "a simple red circle on white background";
    private static final String IMAGE_TEST_SIZE = "1024x1024";

    private final LlmModelMapper llmModelMapper;
    private final OpenAiCompatibleClient openAiCompatibleClient;
    private final ImageGenerationClient imageGenerationClient;
    private final AiAuditService auditService;
    private final AppProperties properties;

    public LlmModelService(LlmModelMapper llmModelMapper,
                           OpenAiCompatibleClient openAiCompatibleClient,
                           ImageGenerationClient imageGenerationClient,
                           AiAuditService auditService,
                           AppProperties properties) {
        this.llmModelMapper = llmModelMapper;
        this.openAiCompatibleClient = openAiCompatibleClient;
        this.imageGenerationClient = imageGenerationClient;
        this.auditService = auditService;
        this.properties = properties;
    }

    // ---------- 查询 ----------

    public List<LlmModelView> list() {
        return llmModelMapper.selectList(new LambdaQueryWrapper<LlmModel>()
                        .orderByDesc(LlmModel::getIsDefault)
                        .orderByAsc(LlmModel::getId))
                .stream()
                .map(this::toView)
                .toList();
    }

    /** 模型选择器选项（启用中；scene 指定时返回该场景 + GENERAL） */
    public List<LlmModelOption> options(String scene) {
        LambdaQueryWrapper<LlmModel> wrapper = new LambdaQueryWrapper<LlmModel>()
                .eq(LlmModel::getEnabled, 1)
                .orderByDesc(LlmModel::getIsDefault)
                .orderByAsc(LlmModel::getId);
        if (scene != null && !scene.isBlank()) {
            if (!AiScene.isValid(scene)) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "scene 取值不合法");
            }
            wrapper.and(q -> q.eq(LlmModel::getScene, scene)
                    .or().eq(LlmModel::getScene, AiScene.GENERAL.getCode()));
        }
        return llmModelMapper.selectList(wrapper)
                .stream()
                .map(m -> new LlmModelOption(m.getId(), m.getName(), m.getModelId(), m.getScene()))
                .toList();
    }

    // ---------- 写操作 ----------

    @Transactional
    public Long create(LlmModelSaveRequest request) {
        validate(request, null);
        if (isBlank(request.apiKey())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "新增时 API Key 不能为空");
        }
        LlmModel model = new LlmModel();
        model.setName(request.name().trim());
        model.setProvider(request.provider().trim());
        model.setBaseUrl(request.baseUrl().trim());
        model.setApiKey(request.apiKey().trim());
        model.setModelId(request.modelId().trim());
        model.setScene(request.scene().trim());
        model.setEnabled(1);
        model.setIsDefault(0);
        model.setRemark(request.remark());
        llmModelMapper.insert(model);
        return model.getId();
    }

    @Transactional
    public void update(Long id, LlmModelSaveRequest request) {
        requireModel(id);
        validate(request, id);
        LlmModel model = new LlmModel();
        model.setId(id);
        model.setName(request.name().trim());
        model.setProvider(request.provider().trim());
        model.setBaseUrl(request.baseUrl().trim());
        model.setModelId(request.modelId().trim());
        model.setScene(request.scene().trim());
        model.setRemark(request.remark());
        // apiKey 留空 = 保留原值
        if (!isBlank(request.apiKey())) {
            model.setApiKey(request.apiKey().trim());
        }
        llmModelMapper.updateById(model);
    }

    @Transactional
    public void delete(Long id) {
        requireModel(id);
        llmModelMapper.deleteById(id);
    }

    @Transactional
    public void setEnabled(Long id, boolean enabled) {
        requireModel(id);
        LlmModel model = new LlmModel();
        model.setId(id);
        model.setEnabled(enabled ? 1 : 0);
        llmModelMapper.updateById(model);
    }

    /** 设为全局默认：事务内清除其他行的 is_default，保证全表至多一条为 1 */
    @Transactional
    public void setDefault(Long id) {
        LlmModel model = requireModel(id);
        if (model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "停用状态的模型不能设为默认");
        }
        LlmModel clear = new LlmModel();
        clear.setIsDefault(0);
        llmModelMapper.update(clear, new LambdaQueryWrapper<LlmModel>()
                .eq(LlmModel::getIsDefault, 1)
                .ne(LlmModel::getId, id));
        LlmModel set = new LlmModel();
        set.setId(id);
        set.setIsDefault(1);
        llmModelMapper.updateById(set);
    }

    // ---------- 连接测试 ----------

    /**
     * 由后端真实发起一次最小请求验证连通性；失败如实返回原因，不伪装成功。
     * V2.11 M5 第二步：IMAGE 场景模型改为真实生成一张测试图片验证图像生成能力
     * （文本协议连通不等于图像可用，须以 images/generations 实际调用为准）。
     */
    public LlmModelTestResponse test(Long id) {
        LlmModel model = requireModel(id);
        boolean imageScene = AiScene.IMAGE.getCode().equals(model.getScene());
        return imageScene ? testImageModel(model) : testTextModel(model);
    }

    private LlmModelTestResponse testTextModel(LlmModel model) {
        long start = System.currentTimeMillis();
        int timeout = Math.min(TEST_TIMEOUT_CAP_SECONDS, properties.getAi().getTimeoutSeconds());
        try {
            LlmResponse response = openAiCompatibleClient.chat(
                    model.getBaseUrl(), model.getApiKey(), model.getModelId(),
                    TEST_MESSAGES, 0.0, 64, timeout);
            int durationMs = (int) (System.currentTimeMillis() - start);
            auditService.record(AiCallType.LLM_TEST, null, model.getProvider(),
                    response.modelName(), "connection-test", truncate(response.content()),
                    "SUCCESS", null, durationMs);
            return LlmModelTestResponse.success(durationMs, response.modelName());
        } catch (OpenAiCompatibleClient.CallFailure e) {
            int durationMs = (int) (System.currentTimeMillis() - start);
            auditService.record(AiCallType.LLM_TEST, null, model.getProvider(),
                    model.getModelId(), "connection-test", null,
                    "FAILED", e.getMessage(), durationMs);
            return LlmModelTestResponse.failure(durationMs, e.getMessage());
        }
    }

    private LlmModelTestResponse testImageModel(LlmModel model) {
        long start = System.currentTimeMillis();
        int timeout = IMAGE_TEST_TIMEOUT_CAP_SECONDS;
        try {
            ImageGenerationClient.GeneratedImage generated = imageGenerationClient.generate(
                    model.getBaseUrl(), model.getApiKey(), model.getModelId(),
                    IMAGE_TEST_PROMPT, IMAGE_TEST_SIZE, timeout);
            int durationMs = (int) (System.currentTimeMillis() - start);
            auditService.record(AiCallType.LLM_TEST, null, model.getProvider(),
                    model.getModelId(), "connection-test:" + IMAGE_TEST_SIZE,
                    "generated-bytes:" + generated.imageBytes().length,
                    "SUCCESS", null, durationMs);
            return LlmModelTestResponse.success(durationMs, model.getModelId(),
                    String.format(Locale.ROOT,
                            "图像生成验证成功：已实际生成一张 %s 测试图片（%d KB），图像能力可用",
                            IMAGE_TEST_SIZE, generated.imageBytes().length / 1024));
        } catch (ImageGenerationClient.CallFailure e) {
            int durationMs = (int) (System.currentTimeMillis() - start);
            auditService.record(AiCallType.LLM_TEST, null, model.getProvider(),
                    model.getModelId(), "connection-test", null,
                    "FAILED", e.getMessage(), durationMs);
            return LlmModelTestResponse.failure(durationMs, e.getMessage());
        }
    }

    // ---------- 内部 ----------

    private LlmModel requireModel(Long id) {
        LlmModel model = llmModelMapper.selectById(id);
        if (model == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型配置不存在");
        }
        return model;
    }

    private void validate(LlmModelSaveRequest request, Long excludeId) {
        if (!SUPPORTED_PROVIDER.equals(request.provider())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "暂不支持的供应商标识，当前仅支持 openai-compatible");
        }
        if (!AiScene.isValid(request.scene())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "适用场景取值不合法（CHAT/GRADE/VARIANT/SCRIPT/VIDEO/IMAGE/GENERAL）");
        }
        String baseUrl = request.baseUrl() == null ? "" : request.baseUrl().trim();
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "接口地址必须以 http:// 或 https:// 开头");
        }
        Long count = llmModelMapper.selectCount(new LambdaQueryWrapper<LlmModel>()
                .eq(LlmModel::getName, request.name().trim())
                .ne(excludeId != null, LlmModel::getId, excludeId));
        if (count != null && count > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "模型名称已存在");
        }
    }

    private LlmModelView toView(LlmModel model) {
        return new LlmModelView(model.getId(), model.getName(), model.getProvider(),
                model.getBaseUrl(), maskKey(model.getApiKey()), model.getModelId(),
                model.getScene(), model.getEnabled(), model.getIsDefault(),
                model.getRemark(), model.getCreatedAt(), model.getUpdatedAt());
    }

    /** 密钥脱敏：仅保留前 2 后 4；长度不足则全遮蔽 */
    private static String maskKey(String apiKey) {
        if (apiKey == null || apiKey.length() <= 8) {
            return "****";
        }
        return apiKey.substring(0, 2) + "****" + apiKey.substring(apiKey.length() - 4);
    }

    private static String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= 200 ? text : text.substring(0, 200);
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
