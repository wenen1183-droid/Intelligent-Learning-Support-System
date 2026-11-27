package com.zhuxue.smartstudy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

/**
 * 说明：不使用 @MapperScan。所有 Mapper 接口均已标注 @Mapper，
 * 由 Spring Boot 自动扫描注册（覆盖 module/audit/infra 全部子包），
 * 避免按包扫描把 AI Provider 等非 Mapper 接口误注册为 Mapper Bean。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class SmartStudyApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(SmartStudyApplication.class, args);
    }
}
