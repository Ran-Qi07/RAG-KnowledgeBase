package com.rag.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置。
 * 开发模式下前端 Vite(5173) 与后端(8080) 不同源，需要 CORS 放行并允许携带 Cookie。
 * 生产环境建议用 Nginx 将前后端代理到同一域名下，天然同源。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                // 允许本地前端开发服务器；新增环境在此追加
                .allowedOrigins("http://localhost:5173", "http://127.0.0.1:5173")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                // 必须允许凭证，否则浏览器不会携带 Session Cookie
                .allowCredentials(true)
                .maxAge(3600);
    }
}
