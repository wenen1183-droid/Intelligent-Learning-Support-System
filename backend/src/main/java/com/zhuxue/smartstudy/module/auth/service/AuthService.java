package com.zhuxue.smartstudy.module.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.module.auth.dto.ChangePasswordRequest;
import com.zhuxue.smartstudy.module.auth.dto.LoginRequest;
import com.zhuxue.smartstudy.module.auth.dto.LoginResponse;
import com.zhuxue.smartstudy.module.auth.dto.MeResponse;
import com.zhuxue.smartstudy.module.schoolclass.entity.ClassMember;
import com.zhuxue.smartstudy.module.schoolclass.mapper.ClassMemberMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.security.jwt.JwtTokenProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 认证业务：登录、登出、当前用户、修改密码。
 * 登录失败对外统一提示“账号或密码错误”，不区分账号不存在与密码错误（防账号枚举）。
 */
@Service
public class AuthService {

    /** 账号不存在时用于消耗等量 CPU，避免通过响应时间探测账号是否存在 */
    private static final String DUMMY_HASH = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final UserMapper userMapper;
    private final ClassMemberMapper classMemberMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final LoginAttemptGuard loginAttemptGuard;

    public AuthService(UserMapper userMapper,
                       ClassMemberMapper classMemberMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider jwtTokenProvider,
                       LoginAttemptGuard loginAttemptGuard) {
        this.userMapper = userMapper;
        this.classMemberMapper = classMemberMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.loginAttemptGuard = loginAttemptGuard;
    }

    @Transactional
    public LoginResponse login(LoginRequest request) {
        String account = request.account().trim();
        loginAttemptGuard.check(RequestContext.getIp(), account);

        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getAccount, account));

        if (user == null) {
            // 仍执行一次哈希比对，保持与密码错误分支相近的耗时
            passwordEncoder.matches(request.password(), DUMMY_HASH);
            loginAttemptGuard.onFailure(RequestContext.getIp(), account);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号或密码错误");
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            loginAttemptGuard.onFailure(RequestContext.getIp(), account);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已被禁用，请联系管理员");
        }

        loginAttemptGuard.onSuccess(account);

        User update = new User();
        update.setLastLoginAt(LocalDateTime.now());
        userMapper.update(update, new LambdaUpdateWrapper<User>().eq(User::getId, user.getId()));
        user.setLastLoginAt(update.getLastLoginAt());

        String token = jwtTokenProvider.generate(user.getId(), user.getAccount(), user.getRole());
        return new LoginResponse(token, jwtTokenProvider.getExpireMinutes() * 60,
                new LoginResponse.UserInfo(user.getId(), user.getAccount(), user.getRealName(), user.getRole()));
    }

    /**
     * JWT 无状态，服务端不维护会话；前端丢弃令牌即登出（黑名单方案待 Q22）。
     */
    public void logout() {
        // 留空：后续若启用令牌黑名单，在此写入失效表
    }

    public MeResponse me() {
        Long userId = SecurityUtils.currentUserId();
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号不存在");
        }
        List<Long> classIds = classMemberMapper
                .selectList(new LambdaQueryWrapper<ClassMember>().eq(ClassMember::getUserId, userId))
                .stream()
                .map(ClassMember::getClassId)
                .distinct()
                .toList();
        return new MeResponse(user.getId(), user.getAccount(), user.getRealName(), user.getRole(), classIds);
    }

    @Transactional
    public void changePassword(ChangePasswordRequest request) {
        Long userId = SecurityUtils.currentUserId();
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号不存在");
        }
        if (!passwordEncoder.matches(request.oldPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "原密码不正确");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "新密码不能与原密码相同");
        }

        User update = new User();
        update.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userMapper.update(update, new LambdaUpdateWrapper<User>().eq(User::getId, userId));
    }
}
