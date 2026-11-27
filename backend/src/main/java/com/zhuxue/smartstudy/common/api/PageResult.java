package com.zhuxue.smartstudy.common.api;

import java.util.List;

/**
 * 统一分页结构：page 从 1 开始，size 默认 20、最大 100。
 */
public record PageResult<T>(List<T> list, long total, int page, int size) {

    public static <T> PageResult<T> of(List<T> list, long total, int page, int size) {
        return new PageResult<>(list, total, page, size);
    }
}
