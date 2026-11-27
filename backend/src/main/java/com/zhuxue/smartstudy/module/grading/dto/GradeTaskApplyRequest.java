package com.zhuxue.smartstudy.module.grading.dto;

import java.util.List;

/**
 * V2.11 采用批改结果请求：questionIds 为空表示采用全部已完成（DONE）题目。
 */
public record GradeTaskApplyRequest(
        List<Long> questionIds
) {
}
