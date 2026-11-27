package com.zhuxue.smartstudy.module.question.mapper;

import com.zhuxue.smartstudy.module.question.entity.Question;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface QuestionMapper extends BaseMapper<Question> {
}