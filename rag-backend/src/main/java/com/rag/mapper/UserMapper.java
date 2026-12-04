package com.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rag.entity.User;
import org.apache.ibatis.annotations.Mapper;

/** 用户表 Mapper */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
