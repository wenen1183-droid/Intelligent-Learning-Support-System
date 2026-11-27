package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelOption;

import java.util.List;

/**
 * 知识图解模块配置状态（V2.11 M5 第一步）。
 * 供前端展示：模型配置情况、未配置时的真实提示、本步尚未实现的动作说明。
 */
public record KnowledgeGraphStatusResponse(
        /** 内容规划模型（文本类）是否可用 */
        boolean contentPlannerConfigured,
        List<LlmModelOption> contentPlannerOptions,
        /** 图像生成模型是否已配置（IMAGE 场景且启用） */
        boolean imageModelConfigured,
        List<LlmModelOption> imageModelOptions,
        /** 图像生成流程是否可用（本步骤未实现，恒 false） */
        boolean imageGenerationReady,
        /** 未配置图像模型时的提示（已配置时为 NULL） */
        String blockedReason
) {

    public static final String NOT_CONFIGURED_REASON = "请联系管理员配置图像生成模型";
    public static final String NOT_IMPLEMENTED_REASON =
            "图片生成流程将在下一步开发，当前仅支持创建图解任务并保留配置";
}
