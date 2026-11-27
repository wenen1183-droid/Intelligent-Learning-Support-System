package com.zhuxue.smartstudy.module.security.service;

/**
 * 安全检查名称与分类目录。
 * <p>
 * 以「场景 + 节点编码 + 规则编码 + 状态」映射专业检查名称与所属安全类别，
 * 复用后端稳定字段；未知节点保留原名称并标为「待归类」，不臆造未实际执行的检查。
 * 模型调用等流程记录归为「流程记录」，不参与安全检查通过数统计。
 */
public final class AiSecurityCheckCatalog {

    public static final String CATEGORY_DATA = "DATA";
    public static final String CATEGORY_MODEL = "MODEL";
    public static final String CATEGORY_APP = "APP";
    public static final String CATEGORY_FLOW = "FLOW";
    public static final String CATEGORY_UNKNOWN = "UNKNOWN";

    public static final String LABEL_DATA = "数据安全";
    public static final String LABEL_MODEL = "模型安全";
    public static final String LABEL_APP = "应用安全";
    public static final String LABEL_FLOW = "流程记录";
    public static final String LABEL_UNKNOWN = "待归类";

    public record Meta(String displayName, String category, String categoryLabel, boolean flowRecord) {
    }

    private AiSecurityCheckCatalog() {
    }

    public static Meta resolve(String scene, String nodeCode, String ruleCode,
                               String status, String fallbackName) {
        String code = nodeCode == null ? "" : nodeCode;
        // 流程记录：模型调用与成绩应用，不作为安全检查计数
        if ("AI_CALL".equals(code)) {
            return flow("KG_IMAGE".equals(scene) ? "图片模型调用" : "模型调用");
        }
        if ("APPLY".equals(code)) {
            return flow("成绩应用状态");
        }
        // 应用安全
        if ("AUTHZ".equals(code) || "AUTH".equals(code)) {
            return app("访问权限校验");
        }
        if ("PUBLISH".equals(code)) {
            // 下发前实际校验班级权限、方案版本、图片状态与 PDF 归属
            return app("发布授权与状态校验");
        }
        if ("OUTPUT_FILTER".equals(code)) {
            // AiGatewayImpl 实际检测 script/iframe/javascript: 等内容
            return app("跨站脚本（XSS）检查");
        }
        if ("IMAGE_FILE".equals(code)) {
            return app("图片文件安全校验");
        }
        if ("FILE".equals(code)) {
            return app("文件上传安全校验");
        }
        if ("PARSE".equals(code)) {
            return app("文档解析安全检查");
        }
        if ("PREVIEW".equals(code)) {
            return app("访问权限校验");
        }
        if ("CONFIRM".equals(code)) {
            return app("入库条件校验");
        }
        // 数据安全
        if ("DATA".equals(code)) {
            boolean masked = "MASKED".equals(status)
                    || (ruleCode != null && ruleCode.startsWith("MASK_"));
            return masked ? data("敏感信息脱敏检查") : data("数据外发检查");
        }
        // 模型安全
        if ("INPUT".equals(code) || "IMAGE_PROMPT".equals(code)) {
            return model("提示词注入检查");
        }
        if ("OUTPUT".equals(code)) {
            return model("GRADE".equals(scene) ? "模型评分结果校验" : "模型输出结构校验");
        }
        if ("CONTENT".equals(code)) {
            // 导入文档正文的提示注入检查
            return model("提示词注入检查");
        }
        return new Meta(fallbackName == null ? "未知检查" : fallbackName,
                CATEGORY_UNKNOWN, LABEL_UNKNOWN, false);
    }

    private static Meta app(String name) {
        return new Meta(name, CATEGORY_APP, LABEL_APP, false);
    }

    private static Meta model(String name) {
        return new Meta(name, CATEGORY_MODEL, LABEL_MODEL, false);
    }

    private static Meta data(String name) {
        return new Meta(name, CATEGORY_DATA, LABEL_DATA, false);
    }

    private static Meta flow(String name) {
        return new Meta(name, CATEGORY_FLOW, LABEL_FLOW, true);
    }
}
