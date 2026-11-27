package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import java.util.List;

/**
 * 学生端知识图解详情（V2.11 M5 第二步）。
 * 图片通过代理接口按 imageId 获取：GET /api/v1/student/knowledge-graphs/images/{imageId}/file。
 */
public record StudentKnowledgeGraphDetailView(
        Long id,
        String title,
        String overview,
        String className,
        String knowledgeNames,
        boolean pdfAvailable,
        List<StudentPage> pages
) {

    public record StudentPage(
            Integer seq,
            String title,
            String explain,
            Long imageId
    ) {
    }
}
