package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import java.util.List;

/**
 * 知识图解内容方案视图（教师预览，V2.11 M5 第二步）。
 */
public record KnowledgeGraphPlanView(
        String title,
        String overview,
        Integer planVersion,
        Boolean confirmed,
        List<KnowledgeGraphPlan.PlanPage> pages
) {
}
