package com.zhuxue.smartstudy.module.question.service;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.question.dto.ImportItemDto;
import com.zhuxue.smartstudy.module.question.dto.OptionDto;
import com.zhuxue.smartstudy.security.filter.InputSanitizer;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * docx 题库解析（需求规格 4.8 / 接口清单 2.4）。
 * <p>
 * 采用纯规则解析（不调用 AI），保证解析耗时可控制在规格 4.7 要求的 15 秒内；
 * 命中提示注入特征的题目在预览中标记 blocked=true，禁止进入 AI 与直接入库。
 */
@Component
public class DocxQuestionParser {

    /** 单份文档最多解析题量，防止超大文档拖垮解析 */
    private static final int MAX_ITEMS = 500;

    static {
        // 收紧解压策略，防御 ZIP 炸弹
        ZipSecureFile.setMinInflateRatio(0.01d);
        ZipSecureFile.setMaxEntrySize(100L * 1024 * 1024);
    }

    private static final Pattern QUESTION_START_NUMBERED =
            Pattern.compile("^\\s*(\\d{1,3})\\s*[.、．)）]\\s*(.*)$");
    private static final Pattern QUESTION_START_CHINESE =
            Pattern.compile("^\\s*第\\s*(\\d{1,3})\\s*题\\s*[.、．)）:：]?\\s*(.*)$");
    private static final Pattern OPTION_LINE =
            Pattern.compile("^\\s*([A-Ha-h])\\s*[.、．)）]\\s*(.*)$");
    private static final Pattern OPTION_SPLIT =
            Pattern.compile("[ \\t]+(?=[A-Ha-h][.、．)）][ \\t]*[^\\s])");
    private static final Pattern ANSWER_LINE =
            Pattern.compile("^\\s*(?:参考)?(?:正确)?答案\\s*[：:]\\s*(.*)$");
    private static final Pattern BLANK_MARKER =
            Pattern.compile("(____+|\\(\\s*\\)|（\\s*）|\\{\\s*\\})");
    private static final Pattern ANSWER_LETTERS = Pattern.compile("[A-Ha-h]");

    private final InputSanitizer inputSanitizer;

    public DocxQuestionParser(InputSanitizer inputSanitizer) {
        this.inputSanitizer = inputSanitizer;
    }

    public List<ImportItemDto> parse(byte[] content) {
        List<String> lines = readLines(content);
        List<List<String>> blocks = splitBlocks(lines);
        if (blocks.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "未识别到题目，请检查文档序号格式（如：1. 题干）");
        }
        if (blocks.size() > MAX_ITEMS) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "单份文档题目数量超过上限 " + MAX_ITEMS);
        }
        List<ImportItemDto> items = new ArrayList<>();
        int itemNo = 1;
        for (List<String> block : blocks) {
            items.add(buildItem(itemNo, block));
            itemNo++;
        }
        return items;
    }

    // ---------- 文本抽取 ----------

    private List<String> readLines(byte[] content) {
        List<String> lines = new ArrayList<>();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
            for (XWPFParagraph paragraph : document.getParagraphs()) {
                addLine(lines, paragraph.getText());
            }
            for (XWPFTable table : document.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        for (XWPFParagraph paragraph : cell.getParagraphs()) {
                            addLine(lines, paragraph.getText());
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "docx 文件无法解析，请确认文件未损坏");
        }
        return lines;
    }

    private void addLine(List<String> lines, String text) {
        if (text == null) {
            return;
        }
        String value = text.replace('\u00a0', ' ').trim();
        if (!value.isEmpty()) {
            lines.add(value);
        }
    }

    private List<List<String>> splitBlocks(List<String> lines) {
        List<List<String>> blocks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String line : lines) {
            int number = matchQuestionNumber(line);
            if (number > 0) {
                if (!current.isEmpty()) {
                    blocks.add(current);
                }
                current = new ArrayList<>();
                current.add(stripQuestionNumber(line));
            } else if (!current.isEmpty()) {
                current.add(line);
            }
        }
        if (!current.isEmpty()) {
            blocks.add(current);
        }
        return blocks;
    }

    private int matchQuestionNumber(String line) {
        Matcher numbered = QUESTION_START_NUMBERED.matcher(line);
        if (numbered.matches()) {
            return Integer.parseInt(numbered.group(1));
        }
        Matcher chinese = QUESTION_START_CHINESE.matcher(line);
        if (chinese.matches()) {
            return Integer.parseInt(chinese.group(1));
        }
        return 0;
    }

    private String stripQuestionNumber(String line) {
        Matcher numbered = QUESTION_START_NUMBERED.matcher(line);
        if (numbered.matches()) {
            return numbered.group(2).trim();
        }
        Matcher chinese = QUESTION_START_CHINESE.matcher(line);
        if (chinese.matches()) {
            return chinese.group(2).trim();
        }
        return line;
    }

    // ---------- 单题解析 ----------

    private ImportItemDto buildItem(int itemNo, List<String> block) {
        List<OptionDto> options = new ArrayList<>();
        List<String> stems = new ArrayList<>();
        List<String> answerParts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (String line : block) {
            Matcher answer = ANSWER_LINE.matcher(line);
            if (answer.matches()) {
                if (!answer.group(1).isBlank()) {
                    answerParts.add(answer.group(1).trim());
                }
                continue;
            }
            if (startsWithOption(line)) {
                options.addAll(parseOptions(line));
                continue;
            }
            stems.add(line);
        }

        StringBuilder stemBuilder = new StringBuilder();
        for (String part : stems) {
            if (stemBuilder.length() > 0) {
                stemBuilder.append('\n');
            }
            stemBuilder.append(part);
        }
        String stem = stemBuilder.toString().trim();
        String answerText = String.join(" ", answerParts).trim();
        String rawText = String.join("\n", block);

        if (stem.isEmpty()) {
            stem = rawText;
            warnings.add("题干为空，已用原文占位，请教师确认");
        }
        if (answerText.isEmpty()) {
            warnings.add("未识别到参考答案，请教师补充");
        }
        if (options.size() == 1) {
            warnings.add("仅识别到 1 个选项，请检查选项格式");
        }

        String questionType = inferType(stem, options, answerText);
        boolean blocked = inputSanitizer.containsInjectionPayload(rawText);
        if (blocked) {
            warnings.add("命中提示注入特征，禁止进入 AI 与直接入库");
        }

        return new ImportItemDto(itemNo, questionType, stem, options, answerText, 3, rawText,
                blocked, warnings, List.of());
    }

    private boolean startsWithOption(String line) {
        return OPTION_LINE.matcher(line).matches();
    }

    private List<OptionDto> parseOptions(String line) {
        List<OptionDto> options = new ArrayList<>();
        String[] segments = OPTION_SPLIT.split(line);
        for (String segment : segments) {
            Matcher matcher = OPTION_LINE.matcher(segment.trim());
            if (matcher.matches()) {
                options.add(new OptionDto(matcher.group(1).toUpperCase(), matcher.group(2).trim()));
            }
        }
        if (options.isEmpty()) {
            Matcher matcher = OPTION_LINE.matcher(line.trim());
            if (matcher.matches()) {
                options.add(new OptionDto(matcher.group(1).toUpperCase(), matcher.group(2).trim()));
            }
        }
        return options;
    }

    private String inferType(String stem, List<OptionDto> options, String answer) {
        if (!options.isEmpty()) {
            int letters = countAnswerLetters(answer);
            if (letters >= 2 || stem.contains("多选") || stem.contains("多项")) {
                return "MULTIPLE_CHOICE";
            }
            return "SINGLE_CHOICE";
        }
        if (stem.contains("判断") || isTrueFalseAnswer(answer)) {
            return "TRUE_FALSE";
        }
        if (BLANK_MARKER.matcher(stem).find() || stem.contains("填空")) {
            return "FILL_BLANK";
        }
        if (stem.contains("翻译") || stem.contains("译为")) {
            return "TRANSLATION";
        }
        if (stem.contains("阅读")) {
            return "READING_COMPREHENSION";
        }
        return "SHORT_ANSWER";
    }

    private int countAnswerLetters(String answer) {
        if (answer == null || answer.isBlank() || answer.length() > 10) {
            return 0;
        }
        Matcher matcher = ANSWER_LETTERS.matcher(answer);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private boolean isTrueFalseAnswer(String answer) {
        if (answer == null) {
            return false;
        }
        String value = answer.trim();
        return "对".equals(value) || "错".equals(value) || "√".equals(value) || "×".equals(value)
                || "正确".equals(value) || "错误".equals(value) || "T".equalsIgnoreCase(value)
                || "F".equalsIgnoreCase(value);
    }
}
