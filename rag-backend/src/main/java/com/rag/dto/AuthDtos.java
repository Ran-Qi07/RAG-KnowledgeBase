package com.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 认证相关请求/响应对象集合。
 * 静态内部类按用途命名，避免小类文件过多。
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    /** 注册请求 */
    @Data
    public static class RegisterRequest {
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 32, message = "用户名长度 3~32 位")
        private String username;

        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度 6~64 位")
        private String password;

        @Size(max = 32, message = "昵称最长 32 位")
        private String nickname;
    }

    /** 登录请求 */
    @Data
    public static class LoginRequest {
        @NotBlank(message = "用户名不能为空")
        private String username;

        @NotBlank(message = "密码不能为空")
        private String password;
    }

    /** 修改密码请求 */
    @Data
    public static class ChangePasswordRequest {
        @NotBlank(message = "原密码不能为空")
        private String oldPassword;

        @NotBlank(message = "新密码不能为空")
        @Size(min = 6, max = 64, message = "新密码长度 6~64 位")
        private String newPassword;
    }

    /** 当前登录用户信息（返回给前端的视图对象） */
    @Data
    public static class UserVO {
        private Long id;
        private String username;
        private String nickname;
        private String role;
        /** 是否需要强制修改密码（初始管理员首次登录） */
        private Boolean mustChangePassword;

        public UserVO(Long id, String username, String nickname, String role, Boolean mustChangePassword) {
            this.id = id;
            this.username = username;
            this.nickname = nickname;
            this.role = role;
            this.mustChangePassword = mustChangePassword;
        }
    }
}
