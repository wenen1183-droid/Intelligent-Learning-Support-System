package com.zhuxue.smartstudy.module.user.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户详情（后台），不含密码哈希。
 */
public record UserDetailResponse(Long id, String account, String realName, String role,
                                 Integer status, LocalDateTime lastLoginAt, LocalDateTime createdAt,
                                 List<Long> classIds) {
}
