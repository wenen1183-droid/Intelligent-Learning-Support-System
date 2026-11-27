package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建知识图解任务请求（V2.11 M5 第一步）。
 * 仅写入教师真实选择的数据（班级/标题/知识点/模型），不产生任何生成结果。
 */
public record KnowledgeGraphTaskCreateRequest(
        @NotNull(message = "班级不能为空")
        Long classId,

        @NotBlank(message = "标题不能为空")
        @Size(max = 128, message = "标题最长 128 字")
        String title,

        @NotEmpty(message = "请至少选择一个知识点")
        @Size(max = 10, message = "单次最多选择 10 个知识点")
        List<Long> knowledgeIds,

        /** 内容规划模型 ID（可空 = 使用通用默认） */
        Long contentModelId,

        /** 图像生成模型 ID（可空；未配置图像模型时可先不选） */
        Long imageModelId
) {
}
