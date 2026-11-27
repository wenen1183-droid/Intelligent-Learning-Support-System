package com.zhuxue.smartstudy.module.assignment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.schoolclass.entity.ClassMember;
import com.zhuxue.smartstudy.module.schoolclass.entity.SchoolClass;
import com.zhuxue.smartstudy.module.schoolclass.mapper.ClassMemberMapper;
import com.zhuxue.smartstudy.module.schoolclass.mapper.SchoolClassMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 教学过程数据域判定（接口清单 3.2 越权规则）：数据域由 class_member 与 school_class.head_teacher_id 推导，
 * 禁止从请求参数读取班级归属。
 */
@Component
public class ClassScopeGuard {

    private final ClassMemberMapper classMemberMapper;
    private final SchoolClassMapper schoolClassMapper;

    public ClassScopeGuard(ClassMemberMapper classMemberMapper,
                           SchoolClassMapper schoolClassMapper) {
        this.classMemberMapper = classMemberMapper;
        this.schoolClassMapper = schoolClassMapper;
    }

    public boolean isMember(Long classId, Long userId, String memberRole) {
        boolean member = classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClassId, classId)
                .eq(ClassMember::getUserId, userId)
                .eq(ClassMember::getMemberRole, memberRole)) > 0;
        if (member) {
            return true;
        }
        return "TEACHER".equals(memberRole) && isHeadTeacher(classId, userId);
    }

    /**
     * 用户所属班级：class_member 记录；教师额外并入其担任班主任的启用班级（FIX-02）。
     */
    public List<Long> classIdsOf(Long userId, String memberRole) {
        List<Long> ids = new ArrayList<>(classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                        .eq(ClassMember::getUserId, userId)
                        .eq(ClassMember::getMemberRole, memberRole))
                .stream()
                .map(ClassMember::getClassId)
                .distinct()
                .toList());
        if ("TEACHER".equals(memberRole)) {
            for (Long classId : headTeacherClassIds(userId)) {
                if (!ids.contains(classId)) {
                    ids.add(classId);
                }
            }
        }
        return ids;
    }

    public Set<Long> teacherClassIds() {
        return classIdsOf(SecurityUtils.currentUserId(), "TEACHER").stream().collect(Collectors.toSet());
    }

    /** 学生必须在目标班级内，否则 40301 */
    public void requireStudentInClass(Long classId) {
        if (!isMember(classId, SecurityUtils.currentUserId(), "STUDENT")) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅本班学生可访问该作业");
        }
    }

    /** 教师必须在目标班级任课（或为该作业布置教师/班主任），否则 40301 */
    public void requireTeacherInClass(Long classId, Long teacherId) {
        Long userId = SecurityUtils.currentUserId();
        if (teacherId != null && teacherId.equals(userId)) {
            return;
        }
        if (!isMember(classId, userId, "TEACHER")) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅本班任课教师可访问该作业");
        }
    }

    private List<Long> headTeacherClassIds(Long userId) {
        return schoolClassMapper.selectList(new LambdaQueryWrapper<SchoolClass>()
                        .eq(SchoolClass::getHeadTeacherId, userId)
                        .eq(SchoolClass::getStatus, 1))
                .stream()
                .map(SchoolClass::getId)
                .distinct()
                .toList();
    }

    private boolean isHeadTeacher(Long classId, Long userId) {
        return schoolClassMapper.selectCount(new LambdaQueryWrapper<SchoolClass>()
                .eq(SchoolClass::getId, classId)
                .eq(SchoolClass::getHeadTeacherId, userId)
                .eq(SchoolClass::getStatus, 1)) > 0;
    }
}
