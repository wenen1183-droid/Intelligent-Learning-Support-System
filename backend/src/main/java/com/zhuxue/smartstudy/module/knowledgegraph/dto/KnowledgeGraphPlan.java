package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 知识图解内容方案（V2.11 M5 第二步）。
 * 由内容规划模型（如 DeepSeek）生成，教师确认后作为图片生成的依据。
 */
public record KnowledgeGraphPlan(
        String title,
        String overview,
        List<PlanPage> pages
) {

    public record PlanPage(
            Integer seq,
            String title,
            String explain,
            String imagePrompt
    ) {
    }

    /**
     * 解析模型输出/库中存储的方案 JSON。
     * 容忍模型输出被 markdown 代码块包裹的情况（去掉 ``` 行再解析）。
     */
    public static KnowledgeGraphPlan parse(ObjectMapper mapper, String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        String cleaned = json.trim();
        if (cleaned.startsWith("```")) {
            int first = cleaned.indexOf('\n');
            int last = cleaned.lastIndexOf("```");
            if (first >= 0 && last > first) {
                cleaned = cleaned.substring(first + 1, last).trim();
            }
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("内容方案不是合法 JSON");
        }
        try {
            return mapper.readValue(cleaned.substring(start, end + 1), KnowledgeGraphPlan.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("内容方案解析失败：" + e.getMessage());
        }
    }
}
