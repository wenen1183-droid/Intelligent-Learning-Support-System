package com.zhuxue.smartstudy.infra.util;

import java.util.regex.Pattern;

/**
 * 敏感信息脱敏：手机号 / 身份证号 / 邮箱。
 * 用于 AI 审计落库前的入参脱敏与模型输出过滤。
 */
public final class MaskUtils {

    private static final Pattern PHONE = Pattern.compile("(1[3-9]\\d)\\d{4}(\\d{4})");
    private static final Pattern ID_CARD = Pattern.compile("\\b(\\d{6})\\d{8,10}([0-9Xx]{4})\\b");
    private static final Pattern EMAIL = Pattern.compile("\\b([A-Za-z0-9_\\-.]{1,3})[A-Za-z0-9_\\-.]*(@[A-Za-z0-9_\\-.]+)\\b");

    private MaskUtils() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = PHONE.matcher(text).replaceAll("$1****$2");
        out = ID_CARD.matcher(out).replaceAll("$1********$2");
        out = EMAIL.matcher(out).replaceAll("$1***$2");
        return out;
    }
}
