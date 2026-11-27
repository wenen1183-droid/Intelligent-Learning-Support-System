package com.zhuxue.smartstudy.infra.storage.mapper;

import com.zhuxue.smartstudy.infra.storage.entity.FileRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FileRecordMapper extends BaseMapper<FileRecord> {
}