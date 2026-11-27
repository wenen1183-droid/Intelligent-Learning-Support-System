package com.zhuxue.smartstudy.module.knowledgegraph.dto;

/**
 * 生成内容方案请求（V2.11 M5 第二步）。
 *
 * @param modelId    显式选择的文本内容规划模型（llm_model.id），空则用任务已选模型或默认路由
 * @param imageCount 期望图片数量（3-8，空默认 6）
 */
public record KnowledgeGraphPlanRequest(
        Long modelId,
        Integer imageCount
) {
}
