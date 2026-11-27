package com.zhuxue.smartstudy.infra.storage;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.infra.storage.entity.FileRecord;
import com.zhuxue.smartstudy.infra.storage.mapper.FileRecordMapper;
import com.zhuxue.smartstudy.infra.storage.service.FileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 临时文件定时清理（安全要求 8.3）：删除 status=TEMP 且 expire_at 已过期的文件记录与磁盘文件。
 * 执行时间由 app.storage.cleanup-cron 配置，默认每天 03:00。
 */
@Component
public class FileCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(FileCleanupJob.class);

    private final FileRecordMapper fileRecordMapper;
    private final FileStorageService fileStorageService;

    public FileCleanupJob(FileRecordMapper fileRecordMapper, FileStorageService fileStorageService) {
        this.fileRecordMapper = fileRecordMapper;
        this.fileStorageService = fileStorageService;
    }

    @Scheduled(cron = "${app.storage.cleanup-cron:0 0 3 * * *}")
    public void cleanup() {
        List<FileRecord> expired = fileRecordMapper.selectList(new LambdaQueryWrapper<FileRecord>()
                .eq(FileRecord::getStatus, "TEMP")
                .lt(FileRecord::getExpireAt, LocalDateTime.now()));
        for (FileRecord record : expired) {
            fileStorageService.deleteQuietly(record);
        }
        if (!expired.isEmpty()) {
            log.info("临时文件清理完成，共删除 {} 条", expired.size());
        }
    }
}
