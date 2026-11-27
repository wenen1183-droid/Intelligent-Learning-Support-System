package com.zhuxue.smartstudy.module.user.mapper;

import com.zhuxue.smartstudy.module.user.entity.User;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<User> {
}