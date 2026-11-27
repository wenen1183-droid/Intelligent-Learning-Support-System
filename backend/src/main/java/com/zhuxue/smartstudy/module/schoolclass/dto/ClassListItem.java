package com.zhuxue.smartstudy.module.schoolclass.dto;

/**
 * 班级列表项（后台分页）。
 */
public record ClassListItem(Long id, String name, String grade, String schoolYear,
                            Long headTeacherId, String headTeacherName,
                            Integer status, long studentCount) {
}
