package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.MessageCitation;
import org.apache.ibatis.annotations.Mapper;

/** 回答引用表 Mapper */
@Mapper
public interface MessageCitationMapper extends BaseMapper<MessageCitation> {
}
