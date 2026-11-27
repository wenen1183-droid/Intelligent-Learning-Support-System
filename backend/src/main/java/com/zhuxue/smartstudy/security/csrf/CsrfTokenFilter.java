package com.zhuxue.smartstudy.security.csrf;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.infra.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Set;

/**
 * CSRF 双重提交校验（需求规格 4.9.3：敏感接口必须携带一次性 CSRF Token）。
 * - 安全方法（GET/HEAD/OPTIONS）下发 XSRF-TOKEN Cookie；
 * - 非安全方法要求请求头 X-CSRF-Token 与 Cookie 值一致；
 * - 登录、健康检查、Swagger 与文档端点豁免。
 */
@Component
public class CsrfTokenFilter extends OncePerRequestFilter {

    public static final String COOKIE_NAME = "XSRF-TOKEN";
    public static final String HEADER_NAME = "X-CSRF-Token";
    /** 本次请求内已下发的 token，供 /auth/csrf 复用，避免重复写 Set-Cookie */
    public static final String TOKEN_ATTRIBUTE = "XSRF_TOKEN_VALUE";

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final Set<String> EXEMPT_PATHS = Set.of(
            "/api/v1/auth/login",
            "/actuator/health",
            "/v3/api-docs",
            "/swagger-ui"
    );

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    /** 令牌有效期：与 Cookie maxAge 一致，超期必须重新获取 */
    private static final long TOKEN_MAX_AGE_MS = Duration.ofHours(2).toMillis();

    private final boolean enabled;
    private final ObjectMapper objectMapper;

    public CsrfTokenFilter(AppProperties properties, ObjectMapper objectMapper) {
        this.enabled = properties.getSecurity().getCsrf().isEnabled();
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        String path = request.getRequestURI();
        return EXEMPT_PATHS.stream().anyMatch(path::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (SAFE_METHODS.contains(request.getMethod())) {
            ensureCookie(request, response);
        } else if (!matches(request)) {
            writeError(response);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private void ensureCookie(HttpServletRequest request, HttpServletResponse response) {
        String existing = readCookie(request);
        if (existing != null && isValid(existing)) {
            request.setAttribute(TOKEN_ATTRIBUTE, existing);
            return;
        }
        String token = generateToken();
        request.setAttribute(TOKEN_ATTRIBUTE, token);
        response.addHeader(HttpHeaders.SET_COOKIE, cookieHeader(token, request.isSecure()));
    }

    /** 生成 32 字节随机 token + 签发时间（URL-safe Base64，无填充） */
    public static String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                + "." + System.currentTimeMillis();
    }

    /** 校验令牌格式与有效期（拒绝过期令牌重放） */
    private static boolean isValid(String token) {
        int separator = token == null ? -1 : token.lastIndexOf('.');
        if (separator <= 0 || separator == token.length() - 1) {
            return false;
        }
        try {
            long issuedAt = Long.parseLong(token.substring(separator + 1));
            long age = System.currentTimeMillis() - issuedAt;
            return age >= 0 && age <= TOKEN_MAX_AGE_MS;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 构造 XSRF-TOKEN Cookie 的 Set-Cookie 头值。 */
    public static String cookieHeader(String token, boolean secure) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, token)
                .path("/")
                .httpOnly(false)
                .secure(secure)
                .sameSite("Strict")
                .maxAge(Duration.ofHours(2))
                .build();
        return cookie.toString();
    }

    /** 读取请求携带的 XSRF-TOKEN Cookie 值，不存在时返回 null。 */
    public static String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private boolean matches(HttpServletRequest request) {
        String cookieValue = readCookie(request);
        String headerValue = request.getHeader(HEADER_NAME);
        return cookieValue != null && headerValue != null
                && isValid(cookieValue)
                && MessageDigest.isEqual(cookieValue.getBytes(StandardCharsets.UTF_8),
                headerValue.getBytes(StandardCharsets.UTF_8));
    }

    private void writeError(HttpServletResponse response) throws IOException {
        response.setStatus(ErrorCode.CSRF_INVALID.getHttpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(),
                ApiResponse.error(ErrorCode.CSRF_INVALID.getCode(), ErrorCode.CSRF_INVALID.getDefaultMessage()));
    }
}
