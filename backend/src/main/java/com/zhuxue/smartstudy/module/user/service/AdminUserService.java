package com.zhuxue.smartstudy.module.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.schoolclass.entity.ClassMember;
import com.zhuxue.smartstudy.module.schoolclass.entity.SchoolClass;
import com.zhuxue.smartstudy.module.schoolclass.mapper.ClassMemberMapper;
import com.zhuxue.smartstudy.module.schoolclass.mapper.SchoolClassMapper;
import com.zhuxue.smartstudy.module.user.dto.AdminUserCreateRequest;
import com.zhuxue.smartstudy.module.user.dto.AdminUserUpdateRequest;
import com.zhuxue.smartstudy.module.user.dto.ResetPasswordRequest;
import com.zhuxue.smartstudy.module.user.dto.UserDetailResponse;
import com.zhuxue.smartstudy.module.user.dto.UserListItem;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 后台用户管理（接口清单 2.2）。删除为软删除（status=0），保留历史关联数据。
 */
@Service
public class AdminUserService {

    private final UserMapper userMapper;
    private final ClassMemberMapper classMemberMapper;
    private final SchoolClassMapper schoolClassMapper;
    private final PasswordEncoder passwordEncoder;

    public AdminUserService(UserMapper userMapper,
                            ClassMemberMapper classMemberMapper,
                            SchoolClassMapper schoolClassMapper,
                            PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.classMemberMapper = classMemberMapper;
        this.schoolClassMapper = schoolClassMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public PageResult<UserListItem> page(int page, int size, String role, String keyword, Integer status) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (role != null && !role.isBlank()) {
            wrapper.eq(User::getRole, role);
        }
        if (status != null) {
            wrapper.eq(User::getStatus, status);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(User::getAccount, kw).or().like(User::getRealName, kw));
        }
        wrapper.orderByDesc(User::getId);

        Page<User> result = userMapper.selectPage(new Page<>(page, size), wrapper);
        List<UserListItem> list = result.getRecords().stream()
                .map(u -> new UserListItem(u.getId(), u.getAccount(), u.getRealName(), u.getRole(),
                        u.getStatus(), u.getLastLoginAt(), u.getCreatedAt()))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    @Transactional
    public Long create(AdminUserCreateRequest request) {
        // 需求规格 FR-21：新增学生/教师必须绑定班级/任课关系
        if (!"ADMIN".equals(request.role())) {
            List<Long> classIds = request.classIds() == null ? List.of()
                    : request.classIds().stream().filter(Objects::nonNull).toList();
            if (classIds.isEmpty()) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "新增学生/教师必须绑定班级");
            }
        }
        User user = new User();
        user.setAccount(request.account().trim());
        user.setRealName(request.realName().trim());
        user.setRole(request.role());
        user.setStatus(1);
        user.setPasswordHash(passwordEncoder.encode(request.initialPassword()));
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "账号已存在");
        }
        syncClassMembers(user.getId(), user.getRole(), request.classIds());
        return user.getId();
    }

    public UserDetailResponse detail(Long id) {
        User user = requireUser(id);
        return new UserDetailResponse(user.getId(), user.getAccount(), user.getRealName(), user.getRole(),
                user.getStatus(), user.getLastLoginAt(), user.getCreatedAt(), classIdsOf(id));
    }

    @Transactional
    public void update(Long id, AdminUserUpdateRequest request) {
        User user = requireUser(id);

        if ("ADMIN".equals(user.getRole())) {
            if (request.status() != null && request.status() == 0) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "不能禁用管理员账号");
            }
            if (request.role() != null && !"ADMIN".equals(request.role())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "不能降级管理员账号");
            }
        }

        User update = new User();
        update.setId(id);
        if (request.realName() != null && !request.realName().isBlank()) {
            update.setRealName(request.realName().trim());
        }
        if (request.role() != null) {
            update.setRole(request.role());
        }
        if (request.status() != null) {
            update.setStatus(request.status());
        }
        if (update.getRealName() != null || update.getRole() != null || update.getStatus() != null) {
            userMapper.updateById(update);
        }

        boolean roleChanged = request.role() != null && !request.role().equals(user.getRole());
        if (request.classIds() != null) {
            syncClassMembers(id, roleChanged ? request.role() : user.getRole(), request.classIds());
        } else if (roleChanged) {
            syncClassMembers(id, request.role(), classIdsOf(id));
        }
    }

    @Transactional
    public void disable(Long id) {
        User user = requireUser(id);
        if ("ADMIN".equals(user.getRole())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "不能禁用管理员账号");
        }
        User update = new User();
        update.setId(id);
        update.setStatus(0);
        userMapper.updateById(update);
    }

    @Transactional
    public void resetPassword(Long id, ResetPasswordRequest request) {
        requireUser(id);
        User update = new User();
        update.setId(id);
        update.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userMapper.updateById(update);
    }

    private User requireUser(Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private List<Long> classIdsOf(Long userId) {
        return classMemberMapper
                .selectList(new LambdaQueryWrapper<ClassMember>().eq(ClassMember::getUserId, userId))
                .stream()
                .map(ClassMember::getClassId)
                .distinct()
                .toList();
    }

    /**
     * 以请求中的 classIds 为准全量同步班级归属：先校验班级存在，再按差集增删。
     */
    private void syncClassMembers(Long userId, String role, List<Long> classIds) {
        if (classIds == null) {
            return;
        }
        Set<Long> target = new HashSet<>();
        for (Long classId : classIds) {
            if (classId != null) {
                target.add(classId);
            }
        }
        if (!target.isEmpty()) {
            long exists = schoolClassMapper.selectCount(
                    new LambdaQueryWrapper<SchoolClass>().in(SchoolClass::getId, target));
            if (exists != target.size()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "班级不存在或已停用");
            }
        }

        Set<Long> current = new HashSet<>(classIdsOf(userId));
        String memberRole = "ADMIN".equals(role) ? "TEACHER" : role;

        for (Long classId : current) {
            if (!target.contains(classId)) {
                classMemberMapper.delete(new LambdaQueryWrapper<ClassMember>()
                        .eq(ClassMember::getClassId, classId)
                        .eq(ClassMember::getUserId, userId));
            }
        }
        for (Long classId : target) {
            if (!current.contains(classId)) {
                ClassMember member = new ClassMember();
                member.setClassId(classId);
                member.setUserId(userId);
                member.setMemberRole(memberRole);
                classMemberMapper.insert(member);
            } else {
                classMemberMapper.update(null, new LambdaUpdateWrapper<ClassMember>()
                        .eq(ClassMember::getClassId, classId)
                        .eq(ClassMember::getUserId, userId)
                        .set(ClassMember::getMemberRole, memberRole));
            }
        }
    }
}
