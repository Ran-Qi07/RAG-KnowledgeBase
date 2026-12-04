package com.rag.security;

import com.rag.common.BizException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 安全上下文工具类。
 * 提供获取当前登录用户 ID / 用户名的静态方法，供 Service 层做数据归属校验。
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    /** 获取当前登录用户，未登录抛业务异常（正常情况已被 Security 拦截） */
    public static LoginUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser loginUser)) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return loginUser;
    }

    /** 当前用户 ID */
    public static Long currentUserId() {
        return currentUser().getUserId();
    }

    /** 当前用户是否为管理员 */
    public static boolean isAdmin() {
        return "ADMIN".equals(currentUser().getRole());
    }
}
