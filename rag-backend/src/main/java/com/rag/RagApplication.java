package com.rag;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 主后端启动类。
 * 职责：装配 Spring Boot、MyBatis-Plus、Spring Security、Spring Session(Redis)。
 * 说明：@EnableScheduling 用于 Outbox 发布器与任务结果消费者的定时轮询。
 */
@EnableScheduling
@EnableAsync
@MapperScan("com.rag.mapper")
@SpringBootApplication
public class RagApplication {

    public static void main(String[] args) {
        SpringApplication.run(RagApplication.class, args);
    }
}
