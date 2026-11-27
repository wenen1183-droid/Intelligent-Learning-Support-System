package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 知识图解任务视图（V2.11 M5 第一步）。
 * images 为空属正常情况：图片生成流程下一步才开发，不伪造任何结果。
 * securityChecks 为后端真实执行的数据/模型/应用安全检查记录。
 */
public record KnowledgeGraphTaskView(
        Long id,
        Long classId,
        String className,
        String title,
        List<Long> knowledgeIdList,
        String knowledgeNames,
        Long contentModelId,
        String contentModelName,
        Long imageModelId,
        String imageModelName,
        String contentPlan,
        Integer planVersion,
        LocalDateTime planConfirmedAt,
        Integer plannedImageCount,
        Integer doneImageCount,
        String status,
        String errorMsg,
        String pdfUrl,
        String publishStatus,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<KnowledgeGraphImageView> images,
        List<AiSecurityCheckView> securityChecks
) {

    public record KnowledgeGraphImageView(
            Long id,
            Integer seq,
            String status,
            String imageUrl,
            String errorMsg,
            Integer planVersion,
            Long securityEventId
    ) {
    }
}
