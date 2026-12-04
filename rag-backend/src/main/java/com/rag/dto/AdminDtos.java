package com.rag.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理员用户管理相关对象集合。
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    /** 用户列表视图对象（不含密码等敏感字段） */
    @Data
    public static class UserAdminVO {
        private Long id;
        private String username;
        private String nickname;
        private String role;
        private String status;
        private LocalDateTime createdAt;
    }
}
