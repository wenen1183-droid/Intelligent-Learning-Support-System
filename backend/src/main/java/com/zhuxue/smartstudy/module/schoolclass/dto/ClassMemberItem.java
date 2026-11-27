package com.zhuxue.smartstudy.module.schoolclass.dto;

import java.time.LocalDateTime;

/**
 * 班级成员项（接口清单 2.2 GET /admin/classes/{id}/members）。
 */
public record ClassMemberItem(Long userId, String account, String realName,
                              String memberRole, LocalDateTime joinedAt) {
}
