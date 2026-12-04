package com.rag.config;

import com.rag.security.CustomUserDetailsService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Spring Security 核心配置。
 *
 * 认证方式：Session ID（JSESSIONID Cookie），不使用 JWT。
 * 要点：
 *  1. CSRF 防护开启，Token 通过 XSRF-TOKEN Cookie 下发给前端
 *     （Cookie 允许 JS 读取，前端每次修改类请求放入 X-XSRF-TOKEN 请求头）。
 *  2. 登录成功后会话固定攻击防护由框架处理（sessionFixation 默认 migrateSession）。
 *  3. /api/admin/** 仅管理员可访问，权限校验在服务端完成。
 *  4. 未登录访问受保护接口返回 401 JSON，而不是跳转登录页（前后端分离）。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * 安全过滤链：定义哪些接口放行、哪些需要角色、CSRF 与异常响应方式。
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // Spring Security 6 默认使用 XOR 掩码处理器，SPA 从 Cookie 读原始 Token
        // 放请求头会导致比对失败，因此显式使用普通处理器并立即生成 Token。
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http
            // CSRF：Cookie 仓库，HttpOnly=false 让前端 JS 能读取 token 并放入请求头
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(csrfHandler))

            .authorizeHttpRequests(auth -> auth
                // 认证相关接口允许匿名访问（登录本身仍受 CSRF 保护）
                .requestMatchers("/api/auth/login", "/api/auth/register", "/api/auth/csrf").permitAll()
                // 管理接口仅 ADMIN 角色
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                // 其余接口必须登录
                .anyRequest().authenticated())

            // 前后端分离：未认证/无权限时返回 JSON，而不是 302 跳转
            .exceptionHandling(handling -> handling
                .authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":401,\"message\":\"未登录或登录已过期\"}");
                })
                .accessDeniedHandler((request, response, ex) -> {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":403,\"message\":\"没有权限执行此操作\"}");
                }))

            // 会话策略：按需创建 Session（登录成功后由 Spring Session 存入 Redis）
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                // 登录成功后更换 Session ID，防会话固定攻击
                .sessionFixation(fixation -> fixation.migrateSession()))

            // 不使用表单登录页和 HTTP Basic，登录由 AuthController 以 JSON 方式完成
            .formLogin(form -> form.disable())
            .httpBasic(basic -> basic.disable())
            .logout(logout -> logout.disable());

        return http.build();
    }

    /** 密码哈希器：Argon2id，Spring Security 推荐参数 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    /** DAO 认证提供者：从数据库加载用户 + Argon2 比对密码 */
    @Bean
    public DaoAuthenticationProvider authenticationProvider(CustomUserDetailsService userDetailsService,
                                                            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    /** 认证管理器：AuthController 手动登录时使用 */
    @Bean
    public AuthenticationManager authenticationManager(DaoAuthenticationProvider provider) {
        return new org.springframework.security.authentication.ProviderManager(provider);
    }
}
