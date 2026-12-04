package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.AuditLog;
import org.apache.ibatis.annotations.Mapper;

/** 审计日志表 Mapper */
@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {
}
