package com.zhuxue.smartstudy.security.outbound;

import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 服务端出站地址校验（SSRF 防护）。
 * <p>
 * 会访问外部地址的两类入口都经过这里：
 * 1. 管理员配置的文本/图像模型 Base URL；
 * 2. 图像服务返回的下载 URL 与重定向目标。
 * 默认只允许公网 http/https；校内模型等私有地址需通过
 * {@code app.security.outbound.allowed-hosts}（逗号分隔主机名或 IP）显式授权。
 */
@Component
public class OutboundUrlGuard {

    /** 出站地址被拒绝（调用方转换为可重试/不可重试的上游错误） */
    public static class OutboundBlockedException extends RuntimeException {
        public OutboundBlockedException(String message) {
            super(message);
        }
    }

    private final Set<String> allowedHosts = new LinkedHashSet<>();
    private final boolean allowPrivate;
    private final SecurityEventService securityEventService;

    public OutboundUrlGuard(Environment environment, SecurityEventService securityEventService) {
        this.securityEventService = securityEventService;
        this.allowPrivate = Boolean.parseBoolean(
                environment.getProperty("app.security.outbound.allow-private", "false"));
        String configured = environment.getProperty("app.security.outbound.allowed-hosts", "");
        if (configured != null && !configured.isBlank()) {
            Arrays.stream(configured.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(s -> s.toLowerCase(Locale.ROOT))
                    .forEach(allowedHosts::add);
        }
    }

    /**
     * 校验 URL 并返回可安全访问的 URI。
     * 校验失败抛 {@link OutboundBlockedException}，同时记录真实安全事件。
     */
    public URI validate(String rawUrl) {
        URI uri;
        try {
            uri = URI.create(rawUrl == null ? "" : rawUrl.trim());
        } catch (Exception e) {
            throw blocked("地址格式非法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw blocked("仅允许 http/https 协议");
        }
        if (uri.getUserInfo() != null) {
            throw blocked("地址不允许包含用户信息");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw blocked("缺少目标主机");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        boolean hostAllowed = allowedHosts.contains(normalizedHost);
        if (allowPrivate || hostAllowed) {
            return uri;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                throw blocked("目标主机无法解析");
            }
            for (InetAddress address : addresses) {
                if (isInternal(address)) {
                    throw blocked("目标地址指向内网或本机");
                }
            }
        } catch (OutboundBlockedException e) {
            throw e;
        } catch (Exception e) {
            throw blocked("目标主机无法解析");
        }
        return uri;
    }

    private boolean isInternal(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // 0.0.0.0/8、100.64.0.0/10（运营商级 NAT）、192.0.0.0/24
            if (first == 0 || first == 192 && second == 0) {
                return true;
            }
            return first == 100 && second >= 64 && second <= 127;
        }
        if (bytes.length == 16) {
            // IPv6 唯一本地地址 fc00::/7
            return (bytes[0] & 0xFE) == 0xFC;
        }
        return true;
    }

    private OutboundBlockedException blocked(String reason) {
        securityEventService.record(SecurityEventService.MODULE_APP, "OUTBOUND_BLOCKED",
                "SSRF_DESTINATION_BLOCKED", "HIGH", "BLOCK", "BLOCKED", null, null,
                "服务端出站地址未通过安全检查：" + reason);
        return new OutboundBlockedException("上游地址未通过出站安全检查：" + reason);
    }
}
