package com.zhuxue.smartstudy.security.filter;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.regex.Pattern;

/**
 * Web 接入层第一层输入过滤（需求规格 4.9.3 / 6.5）。
 * 注意：这里只做基础净化，AI 适配层还会执行独立的第二层校验，二者不能互相替代。
 */
@Component
public class InputSanitizer {

    private static final int MAX_TEXT_LENGTH = 20000;
    private static final Pattern SCRIPT_PATTERN = Pattern.compile(
            "<\\s*(script|iframe|object|embed|link|meta)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern EVENT_HANDLER_PATTERN = Pattern.compile(
            "on\\w+\\s*=", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTROL_CHAR_PATTERN = Pattern.compile("[\\p{Cntrl}&&[^\\r\\n\\t]]");

    /**
     * 文本类输入净化：去控制字符、HTML 实体转义、剔除脚本标签与事件处理器。
     * 返回值只作为纯文本使用，前端不得以 HTML 渲染。
     */
    public String sanitizeText(String input) {
        if (input == null) {
            return null;
        }
        String value = CONTROL_CHAR_PATTERN.matcher(input).replaceAll("");
        value = SCRIPT_PATTERN.matcher(value).replaceAll("");
        value = EVENT_HANDLER_PATTERN.matcher(value).replaceAll("");
        value = HtmlUtils.htmlEscape(value);
        if (value.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("输入内容超出长度限制");
        }
        return value;
    }

    /**
     * 检测危险指令模式，仅用于标记/拦截，不修改原文。
     */
    public boolean containsInjectionPayload(String input) {
        if (input == null) {
            return false;
        }
        String lower = input.toLowerCase();
        return lower.contains("ignore previous instructions")
                || lower.contains("忽略以上")
                || lower.contains("忽略之前")
                || lower.contains("system prompt")
                || lower.contains("system message")
                || lower.contains("you are now")
                || lower.contains("developer mode")
                || lower.contains("jailbreak")
                || lower.contains("越狱模式");
    }
}
