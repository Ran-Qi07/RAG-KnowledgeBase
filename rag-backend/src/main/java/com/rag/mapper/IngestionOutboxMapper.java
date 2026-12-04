package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.IngestionOutbox;
import org.apache.ibatis.annotations.Mapper;

/** 外发事件表 Mapper */
@Mapper
public interface IngestionOutboxMapper extends BaseMapper<IngestionOutbox> {
}
