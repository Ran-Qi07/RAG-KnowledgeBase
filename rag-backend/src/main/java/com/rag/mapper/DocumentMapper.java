package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.Document;
import org.apache.ibatis.annotations.Mapper;

/** 文档表 Mapper */
@Mapper
public interface DocumentMapper extends BaseMapper<Document> {
}
