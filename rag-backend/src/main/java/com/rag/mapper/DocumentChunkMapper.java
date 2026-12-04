package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.DocumentChunk;
import org.apache.ibatis.annotations.Mapper;

/** 文档片段表 Mapper */
@Mapper
public interface DocumentChunkMapper extends BaseMapper<DocumentChunk> {
}
