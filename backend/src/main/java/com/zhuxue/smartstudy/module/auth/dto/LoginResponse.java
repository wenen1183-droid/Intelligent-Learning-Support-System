package com.zhuxue.smartstudy.module.auth.dto;

/**
 * 登录响应（接口清单 2.1）：{token,expiresIn,user{id,account,realName,role}}。
 * expiresIn 单位为秒。
 */
public record LoginResponse(String token, long expiresIn, UserInfo user) {

    public record UserInfo(Long id, String account, String realName, String role) {
    }
}
