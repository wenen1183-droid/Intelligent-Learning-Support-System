package com.zhuxue.smartstudy.security.ratelimit;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.stereotype.Component;

import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * 敏感操作限流（导出、上传）：60 秒滑动窗口，按「用户 + 操作类型」计数。
 * AI 调用限流见 {@link AiRateLimitGuard}；登录限流见 LoginAttemptGuard。
 */
@Component
public class SensitiveActionRateLimitGuard {

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_ENTRIES = 10_000;

    /** 学情导出：每用户每分钟最多 10 次 */
    public static final int EXPORT_PER_MINUTE = 10;
    /** DOCX 上传：每用户每分钟最多 30 次 */
    public static final int UPLOAD_PER_MINUTE = 30;

    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    /** 记录一次敏感操作；超限抛 42901。未登录（系统任务）不限制。 */
    public void acquire(String action, int maxPerMinute) {
        Long userId = SecurityUtils.currentUserId();
        if (userId == null) {
            return;
        }
        String key = userId + ":" + action;
        long now = System.currentTimeMillis();
        Deque<Long> window = windows.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MS) {
                window.pollFirst();
            }
            if (window.size() >= maxPerMinute) {
                throw new BusinessException(ErrorCode.RATE_LIMITED,
                        "操作过于频繁，请稍后重试");
            }
            window.addLast(now);
        }
        evictIfTooLarge(now);
    }

    private void evictIfTooLarge(long now) {
        if (windows.size() < MAX_ENTRIES) {
            return;
        }
        Iterator<Map.Entry<String, Deque<Long>>> iterator = windows.entrySet().iterator();
        while (iterator.hasNext()) {
            Deque<Long> window = iterator.next().getValue();
            synchronized (window) {
                Long last = window.peekLast();
                if (last == null || now - last >= WINDOW_MS) {
                    iterator.remove();
                }
            }
        }
    }
}
