package com.zhuxue.smartstudy.module.assignment.dto;

/**
 * 错因标签视图（answer_error_tag → error_tag）。
 */
public record ErrorTagView(
        Long id,
        String code,
        String name
) {
}
