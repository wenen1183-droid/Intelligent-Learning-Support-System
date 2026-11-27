package com.zhuxue.smartstudy.infra.config;

import com.zhuxue.smartstudy.infra.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动校验：落实《需求规格说明书》4.9.2 与 9.4 设计约束。
 * 1. mock 模式仅允许在 demo-mode 下启动，防止静态 AI 输出冒充正常业务；
 * 2. 非 demo 环境禁止使用 mock Provider；
 * 3. 敏感配置缺失直接失败，且不打印配置值。
 */
@Component
public class AppStartupValidator {

    private static final Logger log = LoggerFactory.getLogger(AppStartupValidator.class);

    private final AppProperties properties;

    public AppStartupValidator(AppProperties properties) {
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void validate() {
        boolean mock = "mock".equalsIgnoreCase(properties.getAi().getMode());
        if (mock && !properties.isDemoMode()) {
            throw new IllegalStateException("AI_MODE=mock 只允许在 APP_DEMO_MODE=true 下启动；正式业务必须配置真实 AI Provider");
        }
        if (!mock) {
            requireConfigured(properties.getAi().getLlm().getBaseUrl(), "AI_LLM_BASE_URL");
            requireConfigured(properties.getAi().getLlm().getApiKey(), "AI_LLM_API_KEY");
            if (properties.getAi().getVideo().getProvider() == null
                    || "mock".equalsIgnoreCase(properties.getAi().getVideo().getProvider())) {
                throw new IllegalStateException("正式业务模式必须配置真实 AIGC 文生视频 Provider（AI_VIDEO_PROVIDER）");
            }
        }
        if (mock) {
            log.warn("DEMO-MODE 已开启：AI 调用使用 Mock Provider，所有审计记录将写入 DEMO-MODE 标记");
        }
    }

    private void requireConfigured(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：" + name);
        }
    }
}
