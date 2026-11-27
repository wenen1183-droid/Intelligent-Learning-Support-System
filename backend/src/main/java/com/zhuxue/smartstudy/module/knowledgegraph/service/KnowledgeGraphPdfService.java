package com.zhuxue.smartstudy.module.knowledgegraph.service;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 知识图解 PDF 合成服务（V2.11 M5 第二步，PDFBox）。
 * 封面（标题/知识点/概述）+ 每张图片一页（页标题 + 图示 + 讲解文字）。
 * 中文字体优先使用系统黑体（simhei.ttf），缺失时降级为无文字版（仅图片），不中断流程。
 */
@Service
public class KnowledgeGraphPdfService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeGraphPdfService.class);

    private static final String[] CANDIDATE_FONTS = {
            "C:\\Windows\\Fonts\\simhei.ttf",
            "C:\\Windows\\Fonts\\msyh.ttc",
            "C:\\Windows\\Fonts\\simsun.ttc"
    };

    /** 单页内容：图片字节 + 方案页信息 */
    public record PageContent(Integer seq, String title, String explain, byte[] imageBytes) {
    }

    /** 合成 PDF 字节；coverOverview 可为空 */
    public byte[] compose(String docTitle, String knowledgeNames, String coverOverview, List<PageContent> pages) {
        try (PDDocument doc = new PDDocument()) {
            PDFont font = loadChineseFont(doc);
            // ---- 封面 ----
            PDPage cover = new PDPage(PDRectangle.A4);
            doc.addPage(cover);
            try (PDPageContentStream cs = new PDPageContentStream(doc, cover)) {
                float width = PDRectangle.A4.getWidth();
                if (font != null) {
                    drawCentered(cs, font, 22f, docTitle, width, 620);
                    drawCentered(cs, font, 12f, "知识点：" + nullToEmpty(knowledgeNames), width, 585);
                    drawCentered(cs, font, 10f,
                            LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy 年 MM 月 dd 日")), width, 560);
                    List<String> lines = wrap(font, 11f, nullToEmpty(coverOverview), width - 120);
                    float y = 500;
                    for (String line : lines) {
                        drawLeft(cs, font, 11f, line, 60, y);
                        y -= 18;
                    }
                } else {
                    log.warn("未找到中文字体（simhei/msyh/simsun），PDF 將不含文字，仅包含图片");
                }
            }
            // ---- 每张图片一页 ----
            for (PageContent page : pages) {
                BufferedImage image = ImageIO.read(new ByteArrayInputStream(page.imageBytes()));
                if (image == null) {
                    throw new BusinessException(ErrorCode.INTERNAL, "图片解码失败，无法合成 PDF");
                }
                PDPage pd = new PDPage(PDRectangle.A4);
                doc.addPage(pd);
                PDImageXObject ximage = isJpeg(page.imageBytes())
                        ? JPEGFactory.createFromImage(doc, image)
                        : LosslessFactory.createFromImage(doc, image);
                try (PDPageContentStream cs = new PDPageContentStream(doc, pd)) {
                    float pageWidth = PDRectangle.A4.getWidth();
                    float pageHeight = PDRectangle.A4.getHeight();
                    float top = pageHeight - 60;
                    if (font != null) {
                        drawCentered(cs, font, 14f, page.seq() + ". " + nullToEmpty(page.title()), pageWidth, top);
                    }
                    // 图片区域：留出上下文字空间
                    float maxImgW = pageWidth - 90;
                    float maxImgH = pageHeight - (font != null ? 240 : 120);
                    float scale = Math.min(maxImgW / image.getWidth(), maxImgH / image.getHeight());
                    float imgW = image.getWidth() * scale;
                    float imgH = image.getHeight() * scale;
                    float imgX = (pageWidth - imgW) / 2;
                    float imgY = pageHeight - 90 - imgH;
                    cs.drawImage(ximage, imgX, imgY, imgW, imgH);
                    if (font != null) {
                        float y = imgY - 28;
                        for (String line : wrap(font, 10.5f, nullToEmpty(page.explain()), pageWidth - 120)) {
                            drawLeft(cs, font, 10.5f, line, 60, y);
                            y -= 16;
                        }
                    }
                }
            }
            var out = new java.io.ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            log.warn("PDF 合成失败：{}", e.getMessage());
            throw new BusinessException(ErrorCode.INTERNAL, "PDF 合成失败：" + e.getMessage());
        }
    }

    private static boolean isJpeg(byte[] bytes) {
        return bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private PDFont loadChineseFont(PDDocument doc) {
        for (String path : CANDIDATE_FONTS) {
            File file = new File(path);
            if (file.isFile()) {
                try {
                    return PDType0Font.load(doc, file);
                } catch (IOException e) {
                    log.warn("加载中文字体失败 path={} err={}", path, e.getMessage());
                }
            }
        }
        return null;
    }

    private void drawCentered(PDPageContentStream cs, PDFont font, float size,
                              String text, float pageWidth, float y) throws IOException {
        String clean = sanitize(text);
        if (clean.isEmpty()) {
            return;
        }
        float textWidth = font.getStringWidth(clean) / 1000 * size;
        float x = Math.max((pageWidth - textWidth) / 2, 20);
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(clean);
        cs.endText();
    }

    private void drawLeft(PDPageContentStream cs, PDFont font, float size,
                          String text, float x, float y) throws IOException {
        String clean = sanitize(text);
        if (clean.isEmpty()) {
            return;
        }
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(clean);
        cs.endText();
    }

    /** 简单贪心换行 */
    private List<String> wrap(PDFont font, float size, String text, float maxWidth) throws IOException {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        // 先按已有换行拆分
        for (String paragraph : text.split("\n")) {
            if (paragraph.isEmpty()) {
                continue;
            }
            StringBuilder current = new StringBuilder();
            for (int start = 0; start < paragraph.length(); ) {
                int codePoint = paragraph.codePointAt(start);
                int charCount = Character.charCount(codePoint);
                String candidate = current + paragraph.substring(start, start + charCount);
                float width = font.getStringWidth(candidate) / 1000 * size;
                if (width > maxWidth && current.length() > 0) {
                    lines.add(current.toString());
                    current = new StringBuilder();
                    continue;
                }
                current.append(paragraph, start, start + charCount);
                start += charCount;
            }
            if (current.length() > 0) {
                lines.add(current.toString());
            }
        }
        return lines;
    }

    /** 去掉 PDF showText 不支持的字符 */
    private String sanitize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        text.codePoints().filter(cp -> cp >= 0x20 && !Character.isWhitespace(cp) || cp == 0x20)
                .forEach(cp -> sb.appendCodePoint(cp));
        return sb.toString().trim();
    }
}
