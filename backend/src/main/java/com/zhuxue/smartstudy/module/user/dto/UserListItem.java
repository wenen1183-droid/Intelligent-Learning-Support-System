package com.zhuxue.smartstudy.module.user.dto;

import java.time.LocalDateTime;

/**
 * 用户列表项（后台分页），不含密码哈希。
 */
public record UserListItem(Long id, String account, String realName, String role,
                           Integer status, LocalDateTime lastLoginAt, LocalDateTime createdAt) {
}
