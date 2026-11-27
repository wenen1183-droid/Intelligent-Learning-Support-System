package com.zhuxue.smartstudy.module.grading.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * V2.11 教师触发 AI 批改任务创建请求。
 * submissionIds 明确绑定具体提交（含作答次数），不与学生维度混淆。
 */
public record GradeTaskCreateRequest(

        @NotEmpty(message = "请选择至少一份提交")
        List<Long> submissionIds,

        /** 要批改的题目（作业题目快照中的 questionId）；为空表示全部题目 */
        List<Long> questionIds,

        /** 使用的模型 ID（可选，空=GRADE 场景默认模型） */
        Long modelId
) {
}
