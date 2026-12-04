package com.rag.controller;

import com.rag.common.Result;
import com.rag.dto.AuthDtos;
import com.rag.security.SecurityUtils;
import com.rag.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

/**
 * 认证控制器：CSRF 令牌、注册、登录、注销、当前用户、修改密码。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /**
     * 获取 CSRF Token。
     * 前端在登录前先调用一次，服务端会种下 XSRF-TOKEN Cookie，
     * 之后所有修改类请求都要带 X-XSRF-TOKEN 请求头。
     */
    @GetMapping("/csrf")
    public Result<String> csrf(CsrfToken token) {
        return Result.ok(token.getToken());
    }

    /** 用户注册 */
    @PostMapping("/register")
    public Result<AuthDtos.UserVO> register(@Valid @RequestBody AuthDtos.RegisterRequest req,
                                            HttpServletRequest request) {
        return Result.ok(authService.register(req, clientIp(request)));
    }

    /** 登录（Session ID 方式，成功后 Cookie 由服务端下发） */
    @PostMapping("/login")
    public Result<AuthDtos.UserVO> login(@Valid @RequestBody AuthDtos.LoginRequest req,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        return Result.ok(authService.login(req, request, response, clientIp(request)));
    }

    /** 注销：销毁 Session 并清空安全上下文 */
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return Result.ok();
    }

    /** 当前登录用户信息 */
    @GetMapping("/me")
    public Result<AuthDtos.UserVO> me() {
        return Result.ok(authService.me(SecurityUtils.currentUserId()));
    }

    /** 修改密码（成功后其他设备的登录会被踢下线） */
    @PostMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody AuthDtos.ChangePasswordRequest req,
                                       HttpServletRequest request) {
        authService.changePassword(SecurityUtils.currentUserId(),
                request.getSession(false).getId(), req, clientIp(request));
        return Result.ok();
    }

    /** 获取客户端 IP（经过 Nginx 时取 X-Forwarded-For） */
    private String clientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) {
            ip = request.getRemoteAddr();
        }
        return ip.split(",")[0].trim();
    }
}
