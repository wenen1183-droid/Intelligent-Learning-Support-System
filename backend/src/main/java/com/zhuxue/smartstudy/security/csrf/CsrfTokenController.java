package com.zhuxue.smartstudy.security.csrf;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 前端在发起敏感操作前获取当前 CSRF Token（与 Cookie 中的值一致）。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class CsrfTokenController {

    @GetMapping("/csrf")
    public ApiResponse<Map<String, String>> token(HttpServletRequest request, HttpServletResponse response) {
        String token = (String) request.getAttribute(CsrfTokenFilter.TOKEN_ATTRIBUTE);
        if (token == null) {
            token = CsrfTokenFilter.readCookie(request);
        }
        if (token == null) {
            token = CsrfTokenFilter.generateToken();
            response.addHeader(HttpHeaders.SET_COOKIE, CsrfTokenFilter.cookieHeader(token, request.isSecure()));
        }
        return ApiResponse.ok(Map.of("token", token));
    }
}
