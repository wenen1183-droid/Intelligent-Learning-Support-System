package com.zhuxue.smartstudy.ai.prompt;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Prompt 模板服务（规格 6.6：System / User 模板分离）。
 * <p>
 * 模板文件位于 classpath:prompts/，system 模板绝不接收用户原始输入；
 * 用户内容只能渲染进 user 模板。占位符格式 {{name}}，渲染后存在未替换占位符视为编程错误。
 */
@Component
public class PromptTemplateService {

    private static final Pattern UNRESOLVED_PLACEHOLDER = Pattern.compile("\\{\\{\\s*[a-zA-Z0-9_]+\\s*}}");

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public String load(String templateName) {
        return cache.computeIfAbsent(templateName, this::read);
    }

    public String render(String templateName, Map<String, String> vars) {
        String out = load(templateName);
        for (Map.Entry<String, String> entry : vars.entrySet()) {
            out = out.replace("{{" + entry.getKey() + "}}",
                    entry.getValue() == null ? "" : entry.getValue());
        }
        if (UNRESOLVED_PLACEHOLDER.matcher(out).find()) {
            throw new IllegalStateException("Prompt 模板存在未替换的占位符: " + templateName);
        }
        return out;
    }

    private String read(String templateName) {
        ClassPathResource resource = new ClassPathResource("prompts/" + templateName + ".txt");
        if (!resource.exists()) {
            throw new IllegalStateException("Prompt 模板不存在: " + templateName);
        }
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Prompt 模板读取失败: " + templateName, e);
        }
    }
}
