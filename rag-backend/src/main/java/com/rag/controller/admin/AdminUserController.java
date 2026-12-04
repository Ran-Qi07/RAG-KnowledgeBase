package com.rag.controller.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.BizException;
import com.rag.common.Result;
import com.rag.dto.AdminDtos;
import com.rag.entity.User;
import com.rag.mapper.UserMapper;
import com.rag.security.SecurityUtils;
import com.rag.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * 管理端-用户管理控制器：列表、启用/停用、重置密码。
 * 安全规则：不能停用自己，不能操作其他管理员账号。
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    /** 用户分页列表 */
    @GetMapping
    public Result<Page<AdminDtos.UserAdminVO>> page(@RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "10") int size,
                                                    @RequestParam(required = false) String keyword) {
        Page<User> result = userMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<User>()
                        .like(keyword != null && !keyword.isBlank(), User::getUsername, keyword)
                        .orderByDesc(User::getCreatedAt));
        Page<AdminDtos.UserAdminVO> voPage = new Page<>(page, size, result.getTotal());
        voPage.setRecords(result.getRecords().stream().map(u -> {
            AdminDtos.UserAdminVO vo = new AdminDtos.UserAdminVO();
            vo.setId(u.getId());
            vo.setUsername(u.getUsername());
            vo.setNickname(u.getNickname());
            vo.setRole(u.getRole());
            vo.setStatus(u.getStatus());
            vo.setCreatedAt(u.getCreatedAt());
            return vo;
        }).toList());
        return Result.ok(voPage);
    }

    /** 启用/停用用户 */
    @PutMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id,
                                     @RequestParam String status,
                                     HttpServletRequest request) {
        if (!"ENABLED".equals(status) && !"DISABLED".equals(status)) {
            throw new BizException("非法的用户状态");
        }
        User target = mustBeOperableUser(id);
        target.setStatus(status);
        userMapper.updateById(target);
        audit("USER_" + status, "用户 " + target.getUsername(), request);
        return Result.ok();
    }

    /**
     * 重置用户密码：生成随机临时密码并强制下次登录修改。
     * 临时密码只在本次响应中返回给管理员，不落日志。
     */
    @PostMapping("/{id}/reset-password")
    public Result<String> resetPassword(@PathVariable Long id, HttpServletRequest request) {
        User target = mustBeOperableUser(id);
        String tempPassword = UUID.randomUUID().toString().substring(0, 10);
        target.setPassword(passwordEncoder.encode(tempPassword));
        target.setMustChangePassword(true);
        userMapper.updateById(target);
        audit("USER_RESET_PWD", "重置用户密码: " + target.getUsername(), request);
        return Result.ok(tempPassword);
    }

    /** 只能操作普通用户，且不能操作自己 */
    private User mustBeOperableUser(Long id) {
        User target = userMapper.selectById(id);
        if (target == null) {
            throw new BizException(404, "用户不存在");
        }
        if ("ADMIN".equals(target.getRole())) {
            throw new BizException("不能操作管理员账号");
        }
        if (target.getId().equals(SecurityUtils.currentUserId())) {
            throw new BizException("不能操作自己的账号");
        }
        return target;
    }

    private void audit(String action, String detail, HttpServletRequest request) {
        auditService.record(SecurityUtils.currentUserId(),
                SecurityUtils.currentUser().getUsername(), action, detail,
                request.getRemoteAddr());
    }
}
