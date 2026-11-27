package com.zhuxue.smartstudy.security;

import com.zhuxue.smartstudy.security.jwt.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 读取当前登录用户。业务模块不得从请求参数读取 userId/role。
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static AuthenticatedUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            return null;
        }
        return user;
    }

    public static Long currentUserId() {
        AuthenticatedUser user = currentUser();
        return user == null ? null : user.id();
    }

    public static String currentRole() {
        AuthenticatedUser user = currentUser();
        return user == null ? null : user.role();
    }
}
