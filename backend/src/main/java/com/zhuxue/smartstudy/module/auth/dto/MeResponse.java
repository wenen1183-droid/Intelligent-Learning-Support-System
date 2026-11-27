package com.zhuxue.smartstudy.module.auth.dto;

import java.util.List;

/**
 * 当前登录用户（接口清单 2.1）：{id,account,realName,role,classIds[]}。
 */
public record MeResponse(Long id, String account, String realName, String role, List<Long> classIds) {
}
