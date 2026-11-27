package com.zhuxue.smartstudy.module.assignment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 作业创建/修改（接口清单 2.6）。
 * 题目来源二选一：显式 questionItems，或 paperId（从试卷题目快照复制）。
 */
public record AssignmentSaveRequest(

        @NotNull(message = "班级不能为空")
        Long classId,

        Long paperId,

        @NotBlank(message = "作业标题不能为空")
        @Size(max = 128, message = "作业标题过长")
        String title,

        @Size(max = 2000, message = "作业说明过长")
        String description,

        LocalDateTime startAt,

        LocalDateTime dueAt,

        Boolean allowLate,

        /**
         * V2.11 主观题批改方式：MANUAL=教师手动 / ON_DEMAND=教师选择题目后触发AI / AUTO=提交后自动AI。
         * 缺省（null）时新建作业默认 ON_DEMAND；修改作业不传则保持原值。
         */
        String subjectiveGradeMode,

        @Valid
        @Size(max = 200, message = "作业题目数量过多")
        List<Item> questionItems
) {
    /** V2.11 合法值校验（在 Service 层调用） */
    public static final List<String> GRADE_MODES = List.of("MANUAL", "ON_DEMAND", "AUTO");

    public record Item(

            @NotNull(message = "试题不能为空")
            Long questionId,

            @NotNull(message = "题序不能为空")
            @Min(value = 1, message = "题序从 1 开始")
            @Max(value = 200, message = "题序过大")
            Integer seq,

            @NotNull(message = "分值不能为空")
            @DecimalMin(value = "0.01", message = "分值必须大于 0")
            @DecimalMax(value = "100", message = "单题分值过大")
            @Digits(integer = 3, fraction = 2, message = "分值最多两位小数")
            BigDecimal score
    ) {
    }
}
