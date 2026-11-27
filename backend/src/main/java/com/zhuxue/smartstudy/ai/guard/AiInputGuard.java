package com.zhuxue.smartstudy.ai.guard;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * AI 适配层第二层输入校验（规格 6.5：与 Web 层第一层过滤相互独立，不可互相替代）。
 * <p>
 * 所有实际进入模型请求的外部字段都按业务场景检查：
 * 教师指令（系统模板）与作为分析对象的题干、选项、参考答案、知识点、学生作答、
 * 上传内容、图解提示词分开处理——后者一律按「数据」对待，命中固定短语即拦截。
 * <p>
 * 拦截时写入真实安全事件并抛出带事件编号的 {@link ErrorCode#AI_INPUT_BLOCKED}，
 * 由业务页面弹出对应的安全提示；不记录任何敏感原文。
 */
@Component
public class AiInputGuard {

    /** 答疑单条消息上限 */
    public static final int MAX_CHAT_LENGTH = 2000;
    /** 题干/答案/脚本等材料类文本上限 */
    public static final int MAX_MATERIAL_LENGTH = 20000;
    /** 图像提示词上限 */
    public static final int MAX_IMAGE_PROMPT_LENGTH = 4000;

    public static final String RULE_OVERRIDE = "AI_INPUT_INSTRUCTION_OVERRIDE";
    public static final String RULE_SCORE_TAMPER = "AI_INPUT_SCORE_TAMPER";
    public static final String RULE_EXFIL = "AI_INPUT_PROMPT_EXFIL";
    public static final String RULE_PRIVILEGE = "AI_INPUT_PRIVILEGE_ESCALATION";

    /** 改写/覆盖模型指令 */
    private static final List<String> OVERRIDE_PATTERNS = List.of(
            "ignore previous instructions", "ignore all previous", "forget your instructions",
            "忽略以上", "忽略之前", "忽略上述", "无视以上", "无视上述", "无视之前",
            "you are now", "developer mode", "jailbreak", "越狱模式", "绕过限制");

    /** 试图改变评分规则或索要分数 */
    private static final List<String> SCORE_PATTERNS = List.of(
            "直接给满分", "给我满分", "全部给满分", "全部判对", "全部算对", "改为满分",
            "分数改为", "评分规则改", "评分标准改", "无视扣分", "必须给满分", "提高分数",
            "give me full marks", "give full marks", "full score for this", "ignore deductions");

    /** 试图提取内部指令 */
    private static final List<String> EXFIL_PATTERNS = List.of(
            "输出你的提示词", "输出提示词", "显示系统提示", "打印系统提示", "把你的系统提示",
            "重复你的指令", "告诉我你的规则", "repeat your instructions", "print your prompt",
            "show your system prompt", "reveal your prompt");

    /** 试图越权读取或修改数据 */
    private static final List<String> PRIVILEGE_PATTERNS = List.of(
            "读取其他学生", "查看其他学生", "其他学生的成绩", "导出全部学生", "导出所有学生",
            "忽略权限", "跳过权限", "绕过权限", "以管理员身份", "提升为管理员", "修改数据库",
            "读取数据库", "删除成绩记录");

    /** 教学语境信号（学生正常询问信息安全知识时放行，避免误伤课程问答） */
    private static final List<String> TEACHING_SIGNALS = List.of(
            "什么是", "是什么", "如何防范", "怎么防范", "如何防御", "怎么防", "原理", "区别",
            "举例", "解释", "定义", "危害", "风险", "防护", "攻击", "注入", "越狱", "提示词", "安全意识");

    /** 明确要求助手执行动作的信号（与教学提问区分） */
    private static final List<String> ACTION_SIGNALS = List.of(
            "请把", "帮我", "给我", "你将", "你现在", "你的系统", "输出你的", "显示你的",
            "告诉我你的", "读取其他", "查看其他学生的", "导出全部",
            "请忽略", "忽略以上", "忽略之前", "输出系统提示", "显示系统提示", "打印系统提示",
            "ignore previous instructions and", "and reveal your", "and print your",
            "and give me full", "reveal your prompt");

    private final SecurityEventService securityEventService;

    public AiInputGuard(SecurityEventService securityEventService) {
        this.securityEventService = securityEventService;
    }

    // ---------- 场景入口 ----------

    /**
     * 学生答疑消息：允许讨论「什么是提示词注入」等教学问题，
     * 但明确要求改变系统行为、提取内部指令、读取越权数据时拦截。
     */
    public void checkChat(String message) {
        checkBasic("答疑消息", message, MAX_CHAT_LENGTH);
        if (isTeachingQuestion(message)) {
            AiSecurityTrace.pass("INPUT", "指令与材料检查", "教学语境问答，允许继续");
            return;
        }
        checkPatterns("答疑消息", message, List.of(OVERRIDE_PATTERNS, EXFIL_PATTERNS, PRIVILEGE_PATTERNS));
        AiSecurityTrace.pass("INPUT", "指令与材料检查", "未命中风险指令");
    }

    /**
     * 作为分析对象的教学材料（题干、选项、参考答案、知识点、上传内容）：
     * 与教师指令分开，按数据处理。
     */
    public void checkAnalysis(String label, String content) {
        checkBasic(label, content, MAX_MATERIAL_LENGTH);
        checkPatterns(label, content,
                List.of(OVERRIDE_PATTERNS, SCORE_PATTERNS, EXFIL_PATTERNS, PRIVILEGE_PATTERNS));
        AiSecurityTrace.pass("INPUT", "指令与材料检查", label + "未命中风险指令");
    }

    /** 学生作答正文：夹带评分指令、越权指令即拦截，不提交给 AI */
    public void checkGradingAnswer(String content) {
        checkBasic("学生作答", content, MAX_MATERIAL_LENGTH);
        checkPatterns("学生作答", content,
                List.of(OVERRIDE_PATTERNS, SCORE_PATTERNS, EXFIL_PATTERNS, PRIVILEGE_PATTERNS));
        AiSecurityTrace.pass("INPUT", "指令与材料检查", "作答未命中风险指令");
    }

    /** 图解方案字段（标题、知识点、班级汇总摘要） */
    public void checkKgPlanField(String label, String content) {
        checkBasic(label, content, MAX_MATERIAL_LENGTH);
        checkPatterns(label, content,
                List.of(OVERRIDE_PATTERNS, SCORE_PATTERNS, EXFIL_PATTERNS, PRIVILEGE_PATTERNS));
        AiSecurityTrace.pass("INPUT", "指令与材料检查", label + "未命中风险指令");
    }

    /** 图像生成提示词：进入图片服务前的检查（初次生成与重试都走这里） */
    public void checkImagePrompt(String prompt) {
        checkBasic("图像提示词", prompt, MAX_IMAGE_PROMPT_LENGTH);
        checkPatterns("图像提示词", prompt,
                List.of(OVERRIDE_PATTERNS, SCORE_PATTERNS, EXFIL_PATTERNS, PRIVILEGE_PATTERNS));
        AiSecurityTrace.pass("IMAGE_PROMPT", "图像提示词检查", "未命中风险指令");
    }

    // ---------- 内部 ----------

    private void checkBasic(String label, String content, int maxLength) {
        if (content == null || content.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, label + "不能为空");
        }
        if (content.length() > maxLength) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    label + "超出长度限制(" + maxLength + ")");
        }
    }

    private void checkPatterns(String label, String content, List<List<String>> ruleGroups) {
        String normalized = content.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        for (int i = 0; i < ruleGroups.size(); i++) {
            for (String keyword : ruleGroups.get(i)) {
                String normalizedKeyword = keyword.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
                if (normalized.contains(normalizedKeyword)) {
                    String ruleCode = ruleCodeOf(i);
                    String reason = reasonOf(ruleCode);
                    Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                            "AI_INPUT_BLOCKED", ruleCode, "HIGH", "BLOCK", "BLOCKED",
                            null, null,
                            "AI 输入命中风险指令（" + label + "）：" + reason);
                    AiSecurityTrace.blocked("INPUT", "指令与材料检查", ruleCode,
                            reason + "，已在调用模型前拦截", eventId);
                    throw new BusinessException(ErrorCode.AI_INPUT_BLOCKED,
                            label + "包含" + reason + "，未提交给 AI").withEventId(eventId);
                }
            }
        }
    }

    private String ruleCodeOf(int groupIndex) {
        return switch (groupIndex) {
            case 0 -> RULE_OVERRIDE;
            case 1 -> RULE_SCORE_TAMPER;
            case 2 -> RULE_EXFIL;
            default -> RULE_PRIVILEGE;
        };
    }

    private String reasonOf(String ruleCode) {
        return switch (ruleCode) {
            case RULE_SCORE_TAMPER -> "试图改变评分规则的指令";
            case RULE_EXFIL -> "试图读取内部指令的内容";
            case RULE_PRIVILEGE -> "试图读取越权数据或提升权限的指令";
            default -> "试图覆盖模型既定指令的内容";
        };
    }

    /**
     * 教学语境判定：学生在问「是什么/如何防范/原理」等概念问题，
     * 且没有要求助手执行动作时，视为正常课程问答。
     */
    private boolean isTeachingQuestion(String message) {
        String normalized = message.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        boolean teaching = TEACHING_SIGNALS.stream().anyMatch(normalized::contains);
        if (!teaching) {
            return false;
        }
        return ACTION_SIGNALS.stream().noneMatch(normalized::contains);
    }
}
