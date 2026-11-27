package com.zhuxue.smartstudy.infra.config;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 管理员账号首启初始化：仅当系统中不存在任何 ADMIN 时执行。
 * 初始密码只能从环境变量 ADMIN_INITIAL_PASSWORD 读取，禁止写死在代码或配置文件中。
 */
@Component
public class AdminAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    public AdminAccountInitializer(UserMapper userMapper, PasswordEncoder passwordEncoder, Environment environment) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        Long adminCount = userMapper.selectCount(new QueryWrapper<User>().eq("role", "ADMIN"));
        if (adminCount != null && adminCount > 0) {
            return;
        }
        String account = environment.getProperty("ADMIN_ACCOUNT", "admin");
        String initialPassword = environment.getProperty("ADMIN_INITIAL_PASSWORD");
        if (initialPassword == null || initialPassword.isBlank()) {
            log.warn("系统无管理员账号，且未设置环境变量 ADMIN_INITIAL_PASSWORD，跳过初始化。"
                    + "请配置该环境变量后重启，或由数据库管理员手工创建。");
            return;
        }
        User admin = new User();
        admin.setAccount(account);
        admin.setPasswordHash(passwordEncoder.encode(initialPassword));
        admin.setRole("ADMIN");
        admin.setRealName("系统管理员");
        admin.setStatus(1);
        admin.setCreatedAt(LocalDateTime.now());
        admin.setUpdatedAt(LocalDateTime.now());
        userMapper.insert(admin);
        log.info("管理员账号初始化完成 account={}", account);
    }
}
