package com.zhuxue.smartstudy.ai.provider.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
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
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * OpenAI 兼容协议真实 HTTP 客户端（V2.11 M1）。
 * <p>
 * 连接参数（base_url / api_key / model_id）来自 llm_model 表配置，由调用方传入；
 * 本类不持有任何密钥，不落库。与 MockLlmProvider 相互独立：
 * 真实模型调用一律经由此类，Mock 回退一律经由 LlmProvider Bean。
 */
@Component
public class OpenAiCompatibleClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleClient.class);

    private final ObjectMapper objectMapper;
    private final OutboundUrlGuard outboundUrlGuard;

    public OpenAiCompatibleClient(ObjectMapper objectMapper, OutboundUrlGuard outboundUrlGuard) {
        this.objectMapper = objectMapper;
        this.outboundUrlGuard = outboundUrlGuard;
    }

    /**
     * 真实调用失败：携带脱敏后的失败原因与可重试标记。
     * retryable=false（4xx 认证/参数类错误）时不应重试。
     */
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

    /**
     * 发起一次 OpenAI 兼容 /chat/completions 请求。
     * 失败统一抛 CallFailure（消息已脱敏，不含 api_key）。
     */
    public LlmResponse chat(String baseUrl, String apiKey, String modelId,
                            List<LlmMessage> messages, double temperature,
                            int maxTokens, int timeoutSeconds) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(timeoutSeconds));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", modelId);
        ArrayNode messageArray = body.putArray("messages");
        for (LlmMessage message : messages) {
            ObjectNode item = messageArray.addObject();
            item.put("role", message.role());
            item.put("content", message.content());
        }
        body.put("temperature", temperature);
        body.put("max_tokens", maxTokens);

        String url = trimTrailingSlash(baseUrl) + "/chat/completions";
        try {
            // SSRF 防护：模型地址来自管理员配置，仍按出站策略校验（内网地址需显式授权）
            outboundUrlGuard.validate(url);
            JsonNode root = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode choices = root == null ? null : root.path("choices");
            if (choices == null || !choices.isArray() || choices.isEmpty()) {
                throw new CallFailure("模型响应缺少 choices 内容", false, false);
            }
            String content = choices.get(0).path("message").path("content").asText("");
            if (content.isEmpty()) {
                throw new CallFailure("模型返回了空内容", false, false);
            }
            String model = root.path("model").asText(modelId);
            return new LlmResponse(content, model);
        } catch (OutboundUrlGuard.OutboundBlockedException e) {
            // 出站地址被拒绝：不可重试，事件已由 OutboundUrlGuard 记录
            log.warn("模型地址被出站策略拒绝 url={} reason={}", sanitizeUrl(url), e.getMessage());
            throw new CallFailure(e.getMessage(), false, false);
        } catch (RestClientResponseException e) {
            // 4xx（认证/参数）不重试；5xx 可重试
            HttpStatusCode status = e.getStatusCode();
            boolean retryable = status.is5xxServerError();
            String message = String.format(Locale.ROOT,
                    "上游接口 HTTP %d（%s）",
                    status.value(),
                    status.is4xxClientError() ? describe4xx(status.value()) : "服务端错误");
            log.warn("OpenAI 兼容调用失败 url={} status={} retryable={}", sanitizeUrl(url), status.value(), retryable);
            throw new CallFailure(message, retryable, false);
        } catch (ResourceAccessException e) {
            boolean timeout = e.getCause() instanceof SocketTimeoutException;
            String message = timeout ? "上游接口连接/读取超时" : "上游接口无法连接：" + e.getCause().getMessage();
            log.warn("OpenAI 兼容调用 IO 失败 url={} timeout={} err={}", sanitizeUrl(url), timeout, e.getCause().getMessage());
            throw new CallFailure(message, true, timeout);
        }
    }

    private static String describe4xx(int status) {
        return switch (status) {
            case 401 -> "认证失败，请检查 API Key";
            case 403 -> "无权访问，请检查 API Key 权限";
            case 404 -> "接口地址不存在，请检查 Base URL";
            case 429 -> "请求过于频繁或额度不足";
            default -> "请求被上游拒绝";
        };
    }

    private static String trimTrailingSlash(String baseUrl) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return "";
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /** 日志脱敏：URL 不含密钥，仅防御性去除查询串 */
    private static String sanitizeUrl(String url) {
        int queryIndex = url.indexOf('?');
        return queryIndex >= 0 ? url.substring(0, queryIndex) : url;
    }
}
