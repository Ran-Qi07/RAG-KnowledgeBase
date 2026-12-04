package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.KnowledgeBase;
import org.apache.ibatis.annotations.Mapper;

/** 知识库表 Mapper */
@Mapper
public interface KnowledgeBaseMapper extends BaseMapper<KnowledgeBase> {
}
