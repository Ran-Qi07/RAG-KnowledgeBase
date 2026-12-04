package com.rag.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.rag.entity.User;
import com.rag.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 初始管理员初始化器。
 * 系统首次启动（不存在任何 ADMIN 用户）时创建 admin/123456，
 * 并标记 mustChangePassword=true，强制首次登录修改密码。
 * 已存在管理员时不做任何事，因此重启不会重置密码。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements ApplicationRunner {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        Long adminCount = userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getRole, "ADMIN"));
        if (adminCount > 0) {
            return;
        }
        User admin = new User();
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode("123456"));
        admin.setNickname("系统管理员");
        admin.setRole("ADMIN");
        admin.setStatus("ENABLED");
        admin.setMustChangePassword(true);
        userMapper.insert(admin);
        log.warn("已创建初始管理员账号 admin/123456，请首次登录后立即修改密码！");
    }
}
