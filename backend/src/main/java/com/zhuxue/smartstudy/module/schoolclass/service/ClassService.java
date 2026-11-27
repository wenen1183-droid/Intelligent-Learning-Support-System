package com.zhuxue.smartstudy.module.schoolclass.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.schoolclass.dto.AddClassMemberRequest;
import com.zhuxue.smartstudy.module.schoolclass.dto.AdminClassSaveRequest;
import com.zhuxue.smartstudy.module.schoolclass.dto.ClassListItem;
import com.zhuxue.smartstudy.module.schoolclass.dto.ClassMemberItem;
import com.zhuxue.smartstudy.module.schoolclass.entity.ClassMember;
import com.zhuxue.smartstudy.module.schoolclass.entity.SchoolClass;
import com.zhuxue.smartstudy.module.schoolclass.dto.MyClassItem;
import com.zhuxue.smartstudy.module.schoolclass.mapper.ClassMemberMapper;
import com.zhuxue.smartstudy.module.schoolclass.mapper.SchoolClassMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 班级与成员管理（接口清单 2.2）。删除为软删除（status=0）。
 */
@Service
public class ClassService {

    private final SchoolClassMapper schoolClassMapper;
    private final ClassMemberMapper classMemberMapper;
    private final UserMapper userMapper;

    public ClassService(SchoolClassMapper schoolClassMapper,
                        ClassMemberMapper classMemberMapper,
                        UserMapper userMapper) {
        this.schoolClassMapper = schoolClassMapper;
        this.classMemberMapper = classMemberMapper;
        this.userMapper = userMapper;
    }

    public PageResult<ClassListItem> page(int page, int size, String keyword) {
        LambdaQueryWrapper<SchoolClass> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(SchoolClass::getName, keyword.trim());
        }
        wrapper.orderByDesc(SchoolClass::getId);

        Page<SchoolClass> result = schoolClassMapper.selectPage(new Page<>(page, size), wrapper);
        List<SchoolClass> records = result.getRecords();

        Map<Long, User> headTeachers = loadUsers(records.stream()
                .map(SchoolClass::getHeadTeacherId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList());

        List<ClassListItem> list = records.stream()
                .map(c -> new ClassListItem(c.getId(), c.getName(), c.getGrade(), c.getSchoolYear(),
                        c.getHeadTeacherId(),
                        headTeacherName(headTeachers, c.getHeadTeacherId()),
                        c.getStatus(),
                        countStudents(c.getId())))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    @Transactional
    public Long create(AdminClassSaveRequest request) {
        validateHeadTeacher(request.headTeacherId());
        SchoolClass entity = new SchoolClass();
        entity.setName(request.name().trim());
        entity.setGrade(request.grade().trim());
        entity.setSchoolYear(request.schoolYear());
        entity.setHeadTeacherId(request.headTeacherId());
        entity.setStatus(1);
        schoolClassMapper.insert(entity);
        return entity.getId();
    }

    @Transactional
    public void update(Long id, AdminClassSaveRequest request) {
        requireClass(id);
        validateHeadTeacher(request.headTeacherId());

        SchoolClass update = new SchoolClass();
        update.setId(id);
        update.setName(request.name().trim());
        update.setGrade(request.grade().trim());
        update.setSchoolYear(request.schoolYear());
        update.setHeadTeacherId(request.headTeacherId());
        schoolClassMapper.updateById(update);
    }

    @Transactional
    public void disable(Long id) {
        requireClass(id);
        SchoolClass update = new SchoolClass();
        update.setId(id);
        update.setStatus(0);
        schoolClassMapper.updateById(update);
    }

    public List<ClassMemberItem> members(Long classId, String memberRole) {
        requireClass(classId);
        LambdaQueryWrapper<ClassMember> wrapper = new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClassId, classId);
        if (memberRole != null && !memberRole.isBlank()) {
            wrapper.eq(ClassMember::getMemberRole, memberRole);
        }
        List<ClassMember> members = classMemberMapper.selectList(wrapper);
        Map<Long, User> users = loadUsers(members.stream().map(ClassMember::getUserId).distinct().toList());
        return members.stream()
                .map(m -> {
                    User user = users.get(m.getUserId());
                    return new ClassMemberItem(m.getUserId(),
                            user == null ? null : user.getAccount(),
                            user == null ? null : user.getRealName(),
                            m.getMemberRole(), m.getJoinedAt());
                })
                .toList();
    }

    @Transactional
    public void addMember(Long classId, AddClassMemberRequest request) {
        requireClass(classId);
        User user = userMapper.selectById(request.userId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        ClassMember member = new ClassMember();
        member.setClassId(classId);
        member.setUserId(request.userId());
        member.setMemberRole(request.memberRole());
        try {
            classMemberMapper.insert(member);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "该用户已是本班成员");
        }
    }

    @Transactional
    public void removeMember(Long classId, Long userId) {
        requireClass(classId);
        int removed = classMemberMapper.delete(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClassId, classId)
                .eq(ClassMember::getUserId, userId));
        if (removed == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "该用户不是本班成员");
        }
    }

    /**
     * 本人所属/任课班级（class_member 记录 + 担任班主任的启用班级）。
     */
    public List<MyClassItem> myClasses(Long userId) {
        List<Long> classIds = new ArrayList<>(classMemberMapper
                .selectList(new LambdaQueryWrapper<ClassMember>().eq(ClassMember::getUserId, userId))
                .stream()
                .map(ClassMember::getClassId)
                .distinct()
                .toList());
        for (Long classId : schoolClassMapper.selectList(new LambdaQueryWrapper<SchoolClass>()
                        .eq(SchoolClass::getHeadTeacherId, userId)
                        .eq(SchoolClass::getStatus, 1))
                .stream()
                .map(SchoolClass::getId)
                .toList()) {
            if (!classIds.contains(classId)) {
                classIds.add(classId);
            }
        }
        if (classIds.isEmpty()) {
            return List.of();
        }
        return schoolClassMapper.selectList(new LambdaQueryWrapper<SchoolClass>()
                        .in(SchoolClass::getId, classIds)
                        .eq(SchoolClass::getStatus, 1)
                        .orderByAsc(SchoolClass::getId))
                .stream()
                .map(c -> new MyClassItem(c.getId(), c.getName(), c.getGrade()))
                .toList();
    }

    private SchoolClass requireClass(Long id) {
        SchoolClass schoolClass = schoolClassMapper.selectById(id);
        if (schoolClass == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "班级不存在");
        }
        return schoolClass;
    }

    private void validateHeadTeacher(Long headTeacherId) {
        if (headTeacherId == null) {
            return;
        }
        User teacher = userMapper.selectById(headTeacherId);
        if (teacher == null || !"TEACHER".equals(teacher.getRole()) || teacher.getStatus() == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "班主任必须是启用状态的教师账号");
        }
    }

    private Map<Long, User> loadUsers(List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private String headTeacherName(Map<Long, User> users, Long headTeacherId) {
        User user = headTeacherId == null ? null : users.get(headTeacherId);
        return user == null ? null : user.getRealName();
    }

    private long countStudents(Long classId) {
        return classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClassId, classId)
                .eq(ClassMember::getMemberRole, "STUDENT"));
    }
}
