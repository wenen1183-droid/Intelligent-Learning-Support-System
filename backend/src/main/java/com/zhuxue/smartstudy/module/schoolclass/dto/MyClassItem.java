package com.zhuxue.smartstudy.module.schoolclass.dto;

/**
 * 本人所属/任课班级（接口清单 2.2 GET /classes/my）。
 */
public record MyClassItem(Long id, String name, String grade) {
}
