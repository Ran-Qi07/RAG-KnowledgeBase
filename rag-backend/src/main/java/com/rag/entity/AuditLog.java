package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计日志实体，对应表 audit_logs。
 * 记录登录、知识库管理、文档管理、用户管理等关键操作。
 */
@Data
@TableName("audit_logs")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String username;

    /** 操作类型，如 LOGIN / LOGIN_FAIL / KB_CREATE / DOC_DELETE / USER_DISABLE */
    private String action;

    private String detail;
    private String ip;

    private LocalDateTime createdAt;
}
