package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户实体，对应表 users。
 * role: ADMIN / USER；status: ENABLED / DISABLED。
 */
@Data
@TableName("users")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录名，唯一 */
    private String username;

    /** Argon2id 哈希密码 */
    private String password;

    /** 显示名 */
    private String nickname;

    /** 角色：ADMIN / USER */
    private String role;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 是否强制下次登录修改密码（初始管理员为 true） */
    private Boolean mustChangePassword;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
