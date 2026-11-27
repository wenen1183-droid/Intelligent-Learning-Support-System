package com.zhuxue.smartstudy.ai.gateway;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import org.springframework.stereotype.Component;

/**
 * 大模型路由器（V2.11 M1）。
 * <p>
 * 解析顺序（规格《M1 spec 第 4 节》）：
 * 1. 显式指定 modelId：必须存在（40401）且启用（42201）；
 * 2. 场景匹配：scene 相同且启用，is_default 优先，其次 id 最小；
 * 3. 全局默认：enabled=1 且 is_default=1；
 * 4. 均未命中：返回 null，由网关回退到现有 LlmProvider Bean（Mock），行为与 V2.11 之前完全一致。
 */
@Component
public class LlmModelRouter {

    private final LlmModelMapper llmModelMapper;

    public LlmModelRouter(LlmModelMapper llmModelMapper) {
        this.llmModelMapper = llmModelMapper;
    }

    /**
     * @param modelId 前端显式选择的模型 ID，可为 null
     * @return 命中的模型配置；null 表示无配置模型，走 Mock 回退
     */
    public LlmModel resolve(AiScene scene, Long modelId) {
        if (modelId != null) {
            LlmModel model = llmModelMapper.selectById(modelId);
            if (model == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "指定的模型不存在");
            }
            if (model.getEnabled() == null || model.getEnabled() != 1) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "指定的模型已停用");
            }
            return model;
        }
        // 场景匹配：is_default 优先，其次 id 最小
        LlmModel sceneMatch = llmModelMapper.selectOne(new LambdaQueryWrapper<LlmModel>()
                .eq(LlmModel::getScene, scene.getCode())
                .eq(LlmModel::getEnabled, 1)
                .orderByDesc(LlmModel::getIsDefault)
                .orderByAsc(LlmModel::getId)
                .last("LIMIT 1"));
        if (sceneMatch != null) {
            return sceneMatch;
        }
        // 全局默认
        return llmModelMapper.selectOne(new LambdaQueryWrapper<LlmModel>()
                .eq(LlmModel::getEnabled, 1)
                .eq(LlmModel::getIsDefault, 1)
                .last("LIMIT 1"));
    }
}
