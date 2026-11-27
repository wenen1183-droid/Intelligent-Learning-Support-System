package com.zhuxue.smartstudy.security.jwt;

/**
 * 认证通过后放入 SecurityContext 的当前用户信息。
 */
public record AuthenticatedUser(Long id, String account, String role) {
}
