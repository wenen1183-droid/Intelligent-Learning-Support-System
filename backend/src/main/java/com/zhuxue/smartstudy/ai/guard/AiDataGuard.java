package com.zhuxue.smartstudy.ai.guard;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 数据安全：外发前的字段级检查与脱敏（数据安全要求）。
 * <p>
 * 身份字段（姓名、学号、手机号、身份证、邮箱、住址等）留在本系统；
 * 当学生作答正文中主动填写个人信息时，能脱敏且保留评分语义则继续，
 * 脱敏后剩余可评分内容不足（说明作答主要就是身份信息）则转人工复核。
 */
@Component
public class AiDataGuard {

    /**
     * 检查结果。
     *
     * @param text        脱敏后可用于模型请求的文本
     * @param masked      是否发生脱敏
     * @param needsManual 脱敏后无法保留评分语义，必须转人工复核
     * @param rules       命中的脱敏规则编号
     */
    public record DataCheck(String text, boolean masked, boolean needsManual, List<String> rules) {
    }

    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
    private static final Pattern ID_CARD = Pattern.compile("(?<![0-9A-Za-z])(\\d{6})\\d{8,10}([0-9Xx]{4})(?![0-9A-Za-z])");
    private static final Pattern EMAIL = Pattern.compile("\\b([A-Za-z0-9_\\-.]{1,3})[A-Za-z0-9_\\-.]*(@[A-Za-z0-9_\\-.]+\\.[A-Za-z]{2,})\\b");
    private static final Pattern BANK_CARD = Pattern.compile("(?<!\\d)(\\d{4})\\d{8,11}(\\d{4})(?!\\d)");
    private static final Pattern STUDENT_NO = Pattern.compile("(学号|学籍号|考号|准考证号)\\s*[:：]?\\s*([A-Za-z0-9]{4,24})");
    private static final Pattern NAME_FIELD = Pattern.compile("(姓名|学生姓名|名字)\\s*[:：]\\s*([\\u4e00-\\u9fa5·]{2,10})");
    private static final Pattern ADDRESS_FIELD = Pattern.compile("(住址|家庭住址|家庭地址|地址)\\s*[:：]\\s*([^\\n，。;；,]{4,40})");
    private static final Pattern SOCIAL_FIELD = Pattern.compile("(微信|wechat|qq|QQ|钉钉)\\s*[:：]?\\s*([A-Za-z0-9_\\-]{5,24})");

    /**
     * 检查并脱敏学生作答正文：只处理正文，不改变题干、参考答案与满分。
     */
    public DataCheck inspectStudentAnswer(String answer) {
        if (answer == null || answer.isBlank()) {
            return new DataCheck(answer, false, false, List.of());
        }
        List<String> rules = new ArrayList<>();
        String out = answer;
        out = apply(out, PHONE, "$1****$2", "MASK_PHONE", rules);
        out = apply(out, ID_CARD, "$1********$2", "MASK_ID_CARD", rules);
        out = apply(out, EMAIL, "$1***$2", "MASK_EMAIL", rules);
        out = apply(out, BANK_CARD, "$1********$2", "MASK_BANK_CARD", rules);
        out = apply(out, STUDENT_NO, "$1：****", "MASK_STUDENT_NO", rules);
        out = apply(out, NAME_FIELD, "$1：***", "MASK_NAME", rules);
        out = apply(out, ADDRESS_FIELD, "$1：***", "MASK_ADDRESS", rules);
        out = apply(out, SOCIAL_FIELD, "$1：***", "MASK_SOCIAL_ACCOUNT", rules);
        if (rules.isEmpty()) {
            return new DataCheck(answer, false, false, List.of());
        }
        boolean manual = meaningfulLength(out) < 8;
        return new DataCheck(out, true, manual, List.copyOf(rules));
    }

    /** 汇总中使用的脱敏（不改变业务语义，仅遮蔽身份信息） */
    public String maskIdentity(String text) {
        return inspectStudentAnswer(text).text();
    }

    private String apply(String text, Pattern pattern, String replacement, String rule, List<String> rules) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        rules.add(rule);
        matcher.reset();
        return matcher.replaceAll(replacement);
    }

    /** 脱敏后可继续用于评分的内容长度（忽略占位符与标签本身） */
    private int meaningfulLength(String text) {
        String cleaned = text.replaceAll("[*＊]", "")
                .replace("姓名", "").replace("学生姓名", "").replace("名字", "")
                .replace("学号", "").replace("学籍号", "").replace("考号", "").replace("准考证号", "")
                .replace("住址", "").replace("家庭住址", "").replace("家庭地址", "").replace("地址", "")
                .replace("微信", "").replace("wechat", "").replace("QQ", "").replace("qq", "").replace("钉钉", "");
        int count = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (Character.isLetterOrDigit(c) || Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                count++;
            }
        }
        return count;
    }
}
