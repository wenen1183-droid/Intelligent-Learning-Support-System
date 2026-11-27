package com.zhuxue.smartstudy.infra.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 全局配置。所有敏感值（数据库密码、JWT 密钥、AI 密钥）只能来自环境变量，禁止硬编码。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** 赛场应急演示模式：仅在网络完全断开的竞赛现场开启 */
    private boolean demoMode = false;

    private final Cors cors = new Cors();
    private final Security security = new Security();
    private final Ai ai = new Ai();
    private final Storage storage = new Storage();

    @Getter
    @Setter
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173"));
    }

    @Getter
    @Setter
    public static class Security {
        private final Jwt jwt = new Jwt();
        private final Csrf csrf = new Csrf();
        private final RateLimit rateLimit = new RateLimit();
        /** 是否信任代理下发的 X-Forwarded-For；默认 false，防止客户端伪造 IP */
        private boolean trustForwardedHeaders = false;

        @Getter
        @Setter
        public static class Jwt {
            /** 至少 32 字节的随机密钥，仅从环境变量读取 */
            private String secret = "";
            private long expireMinutes = 120;
        }

        @Getter
        @Setter
        public static class Csrf {
            private boolean enabled = true;
        }

        @Getter
        @Setter
        public static class RateLimit {
            private int loginPerMinute = 10;
            private int aiPerMinute = 20;
        }
    }

    @Getter
    @Setter
    public static class Ai {
        /** mock / openai-compatible */
        private String mode = "mock";
        private int timeoutSeconds = 25;
        private int maxRetries = 1;
        private final Llm llm = new Llm();
        private final Video video = new Video();

        @Getter
        @Setter
        public static class Llm {
            private String baseUrl = "";
            private String apiKey = "";
            private String model = "";
        }

        @Getter
        @Setter
        public static class Video {
            private String provider = "mock";
            private String baseUrl = "";
            private String apiKey = "";
        }
    }

    @Getter
    @Setter
    public static class Storage {
        private String uploadDir = "./data/uploads";
        /** 临时文件清理定时任务（默认每天 03:00） */
        private String cleanupCron = "0 0 3 * * *";
    }
}
