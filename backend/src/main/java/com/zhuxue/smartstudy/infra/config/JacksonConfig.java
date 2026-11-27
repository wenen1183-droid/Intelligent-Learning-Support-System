package com.zhuxue.smartstudy.infra.config;

import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.format.DateTimeFormatter;

/**
 * 统一时间序列化：LocalDateTime 一律按 UTC 输出（带 Z 后缀），与响应体 timestamp 保持一致。
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter UTC_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer localDateTimeUtc() {
        return builder -> builder.serializers(new LocalDateTimeSerializer(UTC_FORMATTER));
    }
}
