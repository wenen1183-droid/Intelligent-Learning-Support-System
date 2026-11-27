package com.zhuxue.smartstudy.module.auth.service;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.config.AppProperties;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录防护：IP 每分钟请求限流 + 账号连续失败锁定（接口清单 2.1 约束、Q18）。
 * 单机内存实现；多实例部署时应替换为 Redis 共享计数（P8 安全加固阶段）。
 */
@Component
public class LoginAttemptGuard {

    /** 连续失败达到该次数后锁定账号 */
    private static final int MAX_CONSECUTIVE_FAILURES = 5;

    /** 锁定时长 */
    private static final Duration LOCK_DURATION = Duration.ofMinutes(5);

    /** 内存条目上限，超出时清理过期项，避免恶意刷账号撑爆内存 */
    private static final int MAX_ENTRIES = 10_000;

    private final int loginPerMinute;
    private final SecurityEventService securityEventService;
    private final Map<String, long[]> ipWindows = new ConcurrentHashMap<>();
    private final Map<String, FailureState> failureStates = new ConcurrentHashMap<>();

    public LoginAttemptGuard(AppProperties properties, SecurityEventService securityEventService) {
        this.loginPerMinute = Math.max(1, properties.getSecurity().getRateLimit().getLoginPerMinute());
        this.securityEventService = securityEventService;
    }

    /**
     * 登录前置检查：IP 频率超限或账号处于锁定期则拒绝。
     */
    public void check(String ip, String account) {
        long now = System.currentTimeMillis();
        checkIpRate(ip, now);

        FailureState state = failureStates.get(normalize(account));
        if (state != null && state.lockedUntil > now) {
            long remainSeconds = (state.lockedUntil - now) / 1000 + 1;
            throw new BusinessException(ErrorCode.RATE_LIMITED,
                    "登录失败次数过多，账号已锁定，请 " + remainSeconds + " 秒后重试");
        }
        evictIfTooLarge(now);
    }

    public void onFailure(String ip, String account) {
        recordIpAttempt(ip);
        String key = normalize(account);
        FailureState state = failureStates.computeIfAbsent(key, k -> new FailureState());
        synchronized (state) {
            state.failures++;
            if (state.failures >= MAX_CONSECUTIVE_FAILURES) {
                state.lockedUntil = System.currentTimeMillis() + LOCK_DURATION.toMillis();
                state.failures = 0;
                // 真实应用安全事件：账号连续登录失败触发锁定（不记录账号原文）
                securityEventService.record(SecurityEventService.MODULE_APP, "AUTH_LOCKED",
                        "AUTH_CONSECUTIVE_FAILURE", "HIGH", "BLOCK", "BLOCKED", null, null,
                        "账号连续登录失败 " + MAX_CONSECUTIVE_FAILURES + " 次，已锁定 " + LOCK_DURATION.toMinutes() + " 分钟");
            }
        }
    }

    public void onSuccess(String account) {
        failureStates.remove(normalize(account));
    }

    /** 只检查当前窗口内的失败次数，不自增；成功登录不计入 IP 限流。 */
    private void checkIpRate(String ip, long now) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        long[] window = ipWindows.get(ip);
        if (window == null) {
            return;
        }
        synchronized (window) {
            if (now - window[0] >= 60_000L) {
                window[0] = now;
                window[1] = 0;
                return;
            }
            if (window[1] >= loginPerMinute) {
                throw new BusinessException(ErrorCode.RATE_LIMITED, "登录尝试过于频繁，请稍后重试");
            }
        }
    }

    /** 失败才计入 IP 窗口。 */
    private void recordIpAttempt(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        long[] window = ipWindows.computeIfAbsent(ip, k -> new long[]{now, 0});
        synchronized (window) {
            if (now - window[0] >= 60_000L) {
                window[0] = now;
                window[1] = 0;
            }
            window[1]++;
        }
    }

    private void evictIfTooLarge(long now) {
        if (ipWindows.size() < MAX_ENTRIES && failureStates.size() < MAX_ENTRIES) {
            return;
        }
        Iterator<Map.Entry<String, long[]>> ipIt = ipWindows.entrySet().iterator();
        while (ipIt.hasNext()) {
            long[] window = ipIt.next().getValue();
            if (now - window[0] >= 60_000L) {
                ipIt.remove();
            }
        }
        failureStates.entrySet().removeIf(entry -> {
            FailureState state = entry.getValue();
            return state.lockedUntil <= now && state.failures == 0;
        });
    }

    private String normalize(String account) {
        return account == null ? "" : account.trim().toLowerCase();
    }

    private static final class FailureState {

        private int failures;

        private long lockedUntil;
    }
}
