package com.zhuxue.smartstudy.ai.guard;

import com.zhuxue.smartstudy.infra.config.AppProperties;
import com.zhuxue.smartstudy.infra.util.MaskUtils;
import org.springframework.stereotype.Component;

/**
 * AI 输出过滤：脱敏 + mock 内容追加 [DEMO-MODE] 标记（概要设计：mock 输出必须可识别）。
 */
@Component
public class AiOutputFilter {

    public static final String DEMO_TAG = "[DEMO-MODE] ";

    private final AppProperties properties;

    public AiOutputFilter(AppProperties properties) {
        this.properties = properties;
    }

    /**
     * @see #filter(String, boolean)
     */
    public String filter(String output) {
        return filter(output, true);
    }

    /**
     * 输出过滤（V2.11 M1 增加参数）。
     *
     * @param appendDemoTag true 时按 Mock/演示模式追加 [DEMO-MODE] 标记（原有行为）；
     *                      真实模型调用传 false，避免真实 AI 输出被误标为演示内容
     */
    public String filter(String output, boolean appendDemoTag) {
        if (output == null) {
            return "";
        }
        String filtered = MaskUtils.mask(output);
        filtered = filtered.replaceAll("(?is)<script.*?</script>", "");
        filtered = filtered.replaceAll("(?is)<[^>]+>", "");
        filtered = filtered.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        filtered = filtered.replaceAll("(?i)javascript\\s*:", "javascript&#58;");
        if (appendDemoTag
                && (properties.isDemoMode() || "mock".equals(properties.getAi().getMode()))) {
            filtered = DEMO_TAG + filtered;
        }
        return filtered;
    }
}
