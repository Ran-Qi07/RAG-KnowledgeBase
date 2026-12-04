package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.rag.common.BizException;
import com.rag.dto.AuthDtos;
import com.rag.entity.User;
import com.rag.mapper.UserMapper;
import com.rag.security.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * 认证服务：注册、登录、修改密码。
 *
 * 核心安全逻辑：
 *  1. 登录成功后调用 request.changeSessionId() 更换 Session ID（防会话固定攻击）；
 *  2. SecurityContext 显式保存到 Session（Spring Session 自动持久化到 Redis）；
 *  3. 修改密码后删除该用户的其他登录会话（保留当前会话）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final AuditService auditService;
    /** Spring Session 按用户名索引的会话仓库（repository-type: indexed） */
    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    private final SecurityContextHolderStrategy contextHolderStrategy =
            SecurityContextHolder.getContextHolderStrategy();

    /** 与 Spring Security 默认一致的 SecurityContext 会话存储 */
    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();

    /**
     * 用户注册：默认普通用户角色。
     */
    @Transactional
    public AuthDtos.UserVO register(AuthDtos.RegisterRequest req, String ip) {
        Long exists = userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getUsername, req.getUsername()));
        if (exists > 0) {
            throw new BizException("用户名已存在");
        }
        User user = new User();
        user.setUsername(req.getUsername());
        user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setNickname(req.getNickname() == null || req.getNickname().isBlank()
                ? req.getUsername() : req.getNickname());
        user.setRole("USER");
        user.setStatus("ENABLED");
        user.setMustChangePassword(false);
        userMapper.insert(user);

        auditService.record(user.getId(), user.getUsername(), "REGISTER", "用户注册", ip);
        return new AuthDtos.UserVO(user.getId(), user.getUsername(), user.getNickname(),
                user.getRole(), false);
    }

    /**
     * 登录：认证成功后更换 Session ID 并保存登录态。
     *
     * @param request  当前请求（用于更换 Session ID）
     * @param response 当前响应（保存 SecurityContext 时需要）
     * @return 当前用户信息
     */
    public AuthDtos.UserVO login(AuthDtos.LoginRequest req,
                                 HttpServletRequest request,
                                 HttpServletResponse response,
                                 String ip) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(req.getUsername(), req.getPassword()));
        } catch (BadCredentialsException e) {
            auditService.record(null, req.getUsername(), "LOGIN_FAIL", "用户名或密码错误", ip);
            throw new BizException(401, "用户名或密码错误");
        } catch (DisabledException e) {
            auditService.record(null, req.getUsername(), "LOGIN_FAIL", "账号已停用", ip);
            throw new BizException(403, "账号已被停用，请联系管理员");
        }

        LoginUser loginUser = (LoginUser) authentication.getPrincipal();

        // 1) 确保存在 Session，然后更换 Session ID，防会话固定攻击
        request.getSession(true);
        request.changeSessionId();

        // 2) 将认证结果写入 SecurityContext，并显式保存到 Session
        //    Spring Session 会把 Session 持久化到 Redis，浏览器凭 JSESSIONID 关联
        SecurityContext context = contextHolderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        contextHolderStrategy.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        auditService.record(loginUser.getUserId(), loginUser.getUsername(), "LOGIN", "登录成功", ip);
        return me(loginUser.getUserId());
    }

    /**
     * 修改密码：校验旧密码 → 更新哈希 → 删除该用户其他登录会话。
     */
    @Transactional
    public void changePassword(Long userId, String currentSessionId,
                               AuthDtos.ChangePasswordRequest req, String ip) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        if (!passwordEncoder.matches(req.getOldPassword(), user.getPassword())) {
            throw new BizException("原密码不正确");
        }
        user.setPassword(passwordEncoder.encode(req.getNewPassword()));
        user.setMustChangePassword(false);
        userMapper.updateById(user);

        // 使该用户的其他登录会话失效（保留当前会话），防止旧设备继续访问
        Map<String, ? extends Session> sessions =
                sessionRepository.findByPrincipalName(user.getUsername());
        sessions.keySet().stream()
                .filter(id -> !id.equals(currentSessionId))
                .forEach(sessionRepository::deleteById);

        auditService.record(userId, user.getUsername(), "CHANGE_PASSWORD", "修改密码", ip);
    }

    /** 查询当前用户信息（/api/auth/me） */
    public AuthDtos.UserVO me(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        return new AuthDtos.UserVO(user.getId(), user.getUsername(), user.getNickname(),
                user.getRole(), user.getMustChangePassword());
    }
}
