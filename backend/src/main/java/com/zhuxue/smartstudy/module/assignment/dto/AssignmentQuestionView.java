package com.zhuxue.smartstudy.module.assignment.dto;

import com.zhuxue.smartstudy.module.question.dto.OptionDto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 作业题目快照视图。学生侧 answer 恒为 null（接口清单 2.6：学生 DTO 不含答案）。
 */
public record AssignmentQuestionView(
        Long questionId,
        Integer seq,
        BigDecimal score,
        String questionType,
        String stem,
        List<OptionDto> options,
        Integer difficulty,
        String answer
) {
}
