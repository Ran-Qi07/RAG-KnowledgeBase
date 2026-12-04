package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.IngestionJob;
import org.apache.ibatis.annotations.Mapper;

/** 文档处理任务表 Mapper */
@Mapper
public interface IngestionJobMapper extends BaseMapper<IngestionJob> {
}
