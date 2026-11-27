package com.zhuxue.smartstudy.ai.provider.image;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zhuxue.smartstudy.security.outbound.OutboundUrlGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

/**
 * OpenAI images 兼容协议真实 HTTP 客户端（V2.11 M5 第二步）。
 * <p>
 * 用于豆包（火山方舟 Ark）Seedream 等 OpenAI images 兼容图像生成服务：
 * POST {baseUrl}/images/generations，返回 data[0].url（临时链接）或 data[0].b64_json。
 * 与 {@link com.zhuxue.smartstudy.ai.provider.llm.OpenAiCompatibleClient} 相互独立：
 * 文本对话走 /chat/completions，图像生成走 /images/generations，两类协议不可混用。
 * 本类不持有任何密钥，连接参数由调用方从 llm_model 配置传入。
 * <p>
 * 注意：返回的 remoteUrl 为供应商临时链接（会过期），调用方必须及时下载图片落地存储。
 */
@Component
public class ImageGenerationClient {

    private static final Logger log = LoggerFactory.getLogger(ImageGenerationClient.class);

    /** 生成结果：remoteUrl 与 b64Json 二选一（取决于供应商返回格式） */
    public record GeneratedImage(String remoteUrl, byte[] imageBytes, String mimeType) {
        public boolean hasBytes() {
            return imageBytes != null && imageBytes.length > 0;
        }
    }

    /** 生成失败：携带脱敏原因与可重试标记（语义与文本客户端一致） */
    public static class CallFailure extends RuntimeException {

        private final boolean retryable;
        private final boolean timeout;

        public CallFailure(String message, boolean retryable, boolean timeout) {
            super(message);
            this.retryable = retryable;
            this.timeout = timeout;
        }

        public boolean isRetryable() {
            return retryable;
        }

        public boolean isTimeout() {
            return timeout;
        }
    }

    private final ObjectMapper objectMapper;
    private final OutboundUrlGuard outboundUrlGuard;

    public ImageGenerationClient(ObjectMapper objectMapper, OutboundUrlGuard outboundUrlGuard) {
        this.objectMapper = objectMapper;
        this.outboundUrlGuard = outboundUrlGuard;
    }

    /**
     * 发起一次 OpenAI images 兼容 /images/generations 请求并直接下载图片字节。
     * 失败统一抛 CallFailure（消息已脱敏，不含 api_key）。
     */
    public GeneratedImage generate(String baseUrl, String apiKey, String modelId,
                                   String prompt, String size, int timeoutSeconds) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(timeoutSeconds));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", modelId);
        body.put("prompt", prompt);
        body.put("size", size);
        body.put("response_format", "url");
        // 逐张生成，无需多候选
        body.put("n", 1);

        String url = trimTrailingSlash(baseUrl) + "/images/generations";
        long start = System.currentTimeMillis();
        try {
            // SSRF 防护：图像模型地址来自管理员配置，仍按出站策略校验
            outboundUrlGuard.validate(url);
            // 统一按字节接收：正常响应为 JSON（文本协议），部分供应商可能直接返回
            // 二进制图片（application/octet-stream）。若直接用 body(JsonNode.class)，
            // 遇到二进制响应会抛 UnknownContentTypeException 导致整个任务中断。
            byte[] raw = client.post()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(body)
                    .retrieve()
                    .body(byte[].class);
            if (raw == null || raw.length == 0) {
                throw new CallFailure("图像生成接口返回空响应", true, false);
            }
            if (!looksLikeJson(raw)) {
                // 上游直接返回图片字节（非 JSON 协议响应）
                return new GeneratedImage(null, raw, sniffMime(raw));
            }
            JsonNode root;
            try {
                root = objectMapper.readTree(raw);
            } catch (java.io.IOException e) {
                throw new CallFailure("图像接口响应不是合法 JSON：" + e.getMessage(), false, false);
            }
            JsonNode data = root.path("data");
            if (data == null || !data.isArray() || data.isEmpty()) {
                // 兼容直接返回单对象的供应商（data 为单个对象）
                JsonNode directUrl = root.path("url");
                if (directUrl.isTextual() && !directUrl.asText().isBlank()) {
                    byte[] bytes = download(directUrl.asText(), timeoutSeconds);
                    return new GeneratedImage(directUrl.asText(), bytes, sniffMime(bytes));
                }
                throw new CallFailure("图像接口响应缺少 data 内容", false, false);
            }
            JsonNode first = data.get(0);
            if (first.hasNonNull("url") && !first.get("url").asText("").isBlank()) {
                // 临时 URL：立即下载为字节，避免链接过期
                String remoteUrl = first.get("url").asText();
                byte[] bytes = download(remoteUrl, timeoutSeconds);
                return new GeneratedImage(remoteUrl, bytes, sniffMime(bytes));
            }
            if (first.hasNonNull("b64_json") && !first.get("b64_json").asText("").isBlank()) {
                byte[] bytes = Base64.getDecoder().decode(first.get("b64_json").asText());
                return new GeneratedImage(null, bytes, sniffMime(bytes));
            }
            throw new CallFailure("图像接口响应缺少 url/b64_json 内容", false, false);
        } catch (OutboundUrlGuard.OutboundBlockedException e) {
            log.warn("图像模型地址被出站策略拒绝 url={} reason={}", sanitizeUrl(url), e.getMessage());
            throw new CallFailure(e.getMessage(), false, false);
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            boolean retryable = status.is5xxServerError() || status.value() == 429;
            String message = String.format(Locale.ROOT, "图像生成接口 HTTP %d：%s",
                    status.value(), describeUpstream(e));
            log.warn("图像生成调用失败 url={} status={} retryable={} 耗时={}ms",
                    sanitizeUrl(url), status.value(), retryable, System.currentTimeMillis() - start);
            throw new CallFailure(message, retryable, false);
        } catch (ResourceAccessException e) {
            boolean timeout = e.getCause() instanceof SocketTimeoutException;
            String message = timeout ? "图像生成接口连接/读取超时" : "图像生成接口无法连接：" + e.getCause().getMessage();
            log.warn("图像生成 IO 失败 url={} timeout={} err={}", sanitizeUrl(url), timeout, e.getCause().getMessage());
            throw new CallFailure(message, true, timeout);
        } catch (RestClientException e) {
            // 兜底：响应提取失败、连接重置等，包装为可重试错误避免上层 500
            log.warn("图像生成响应异常 url={} err={}", sanitizeUrl(url), e.getMessage());
            throw new CallFailure("图像生成响应异常：" + e.getMessage(), true, false);
        }
    }

    /**
     * 下载供应商临时图片链接为字节。
     * SSRF 防护：初始地址与每一次重定向都经 OutboundUrlGuard 校验，并限制重定向次数与文件体积。
     */
    public byte[] download(String remoteUrl, int timeoutSeconds) {
        String current = remoteUrl;
        for (int redirects = 0; redirects <= 3; redirects++) {
            HttpURLConnection connection = null;
            try {
                URI uri = outboundUrlGuard.validate(current);
                connection = (HttpURLConnection) uri.toURL().openConnection();
                // 手动处理重定向，确保每一跳都经过出站策略校验
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(timeoutSeconds * 1000);
                connection.setReadTimeout(timeoutSeconds * 1000);
                connection.setRequestProperty("Accept", "image/*");
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.isBlank()) {
                        throw new CallFailure("图片下载重定向缺少目标地址", true, false);
                    }
                    current = uri.resolve(location).toString();
                    continue;
                }
                if (status >= 400) {
                    throw new CallFailure("图片下载失败 HTTP " + status, true, false);
                }
                try (InputStream input = connection.getInputStream();
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    long total = 0;
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        total += read;
                        if (total > 20L * 1024 * 1024) {
                            throw new CallFailure("图片文件超过大小限制", false, false);
                        }
                        output.write(buffer, 0, read);
                    }
                    byte[] bytes = output.toByteArray();
                    if (bytes.length == 0) {
                        throw new CallFailure("图片下载返回空内容", true, false);
                    }
                    return bytes;
                }
            } catch (OutboundUrlGuard.OutboundBlockedException e) {
                throw new CallFailure(e.getMessage(), false, false);
            } catch (CallFailure e) {
                throw e;
            } catch (SocketTimeoutException e) {
                throw new CallFailure("图片下载超时", true, true);
            } catch (IOException e) {
                throw new CallFailure("图片下载无法连接：" + e.getMessage(), true, false);
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        throw new CallFailure("图片下载重定向次数过多", false, false);
    }

    /** 判断响应字节是否为 JSON 文本（非二进制图片） */
    private static boolean looksLikeJson(byte[] raw) {
        for (byte b : raw) {
            int c = b & 0xFF;
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                continue;
            }
            return c == '{' || c == '[';
        }
        return false;
    }

    /** 从上游错误响应体提取 code/message（如实呈现失败原因，便于排查配置问题） */
    private String describeUpstream(RestClientResponseException e) {
        try {
            JsonNode error = objectMapper.readTree(e.getResponseBodyAsString()).path("error");
            String code = error.path("code").asText("");
            String message = error.path("message").asText("");
            String text = (code.isEmpty() ? "" : code + ": ") + message;
            if (!text.isBlank()) {
                return text.length() > 200 ? text.substring(0, 200) : text;
            }
        } catch (Exception ignore) {
            // 响应体不是 JSON 时走通用描述
        }
        return e.getStatusCode().is4xxClientError() ? "请求被上游拒绝" : "服务端错误";
    }

    /** 图片魔数嗅探（PNG/JPEG），默认按 PNG 处理 */
    private static String sniffMime(byte[] bytes) {
        if (bytes != null && bytes.length >= 4
                && (bytes[0] & 0xFF) == 0x89 && (bytes[1] & 0xFF) == 0x50) {
            return "image/png";
        }
        if (bytes != null && bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) {
            return "image/jpeg";
        }
        return "image/png";
    }

    private static String trimTrailingSlash(String baseUrl) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return "";
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private static String sanitizeUrl(String url) {
        int queryIndex = url.indexOf('?');
        return queryIndex >= 0 ? url.substring(0, queryIndex) : url;
    }
}
