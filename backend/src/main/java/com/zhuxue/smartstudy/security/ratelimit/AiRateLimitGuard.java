package com.zhuxue.smartstudy.security.ratelimit;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.config.AppProperties;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.stereotype.Component;

import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * 单用户 AI 调用限流（规格 4.9）：60 秒滑动窗口，超限返回 42901。
 * 单机内存实现，多实例部署时需替换为共享计数（本轮不引入 Redis）。
 */
@Component
public class AiRateLimitGuard {

    private static final long WINDOW_MS = 60_000L;

    private static final int MAX_ENTRIES = 10_000;

    private final int aiPerMinute;

    private final Map<Long, Deque<Long>> windows = new ConcurrentHashMap<>();

    public AiRateLimitGuard(AppProperties properties) {
        this.aiPerMinute = Math.max(1, properties.getSecurity().getRateLimit().getAiPerMinute());
    }

    /** 记录一次 AI 调用；超限抛 42901。未登录（系统任务）不限制。 */
    public void acquire() {
        Long userId = SecurityUtils.currentUserId();
        if (userId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Deque<Long> window = windows.computeIfAbsent(userId, k -> new ConcurrentLinkedDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MS) {
                window.pollFirst();
            }
            if (window.size() >= aiPerMinute) {
                throw new BusinessException(ErrorCode.RATE_LIMITED, "AI 调用过于频繁，请稍后重试");
            }
            window.addLast(now);
        }
        evictIfTooLarge(now);
    }

    private void evictIfTooLarge(long now) {
        if (windows.size() < MAX_ENTRIES) {
            return;
        }
        Iterator<Map.Entry<Long, Deque<Long>>> iterator = windows.entrySet().iterator();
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
