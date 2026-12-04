package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.Conversation;
import org.apache.ibatis.annotations.Mapper;

/** 会话表 Mapper */
@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {
}
