package com.zhuxue.smartstudy.infra.storage.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * file_record 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`file_record`")
public class FileRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long uploaderId;

    /** QUESTION_IMPORT/MICROCOURSE/EXPORT */
    private String bizType;

    /** 原始文件名(展示用) */
    private String originalName;

    /** 服务端生成文件名 */
    private String storedName;

    /** 非Web可执行目录 */
    private String storagePath;

    private String mimeType;

    private Long sizeBytes;

    /** 内容 SHA-256（64 位十六进制） */
    private String sha256;

    /** TEMP/COMMITTED/DELETED */
    private String status;

    /** 临时文件清理时间 */
    private LocalDateTime expireAt;

    private LocalDateTime createdAt;

}