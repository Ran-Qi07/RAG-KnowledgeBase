package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 回答反馈实体，对应表 answer_feedback。
 * 每个用户对同一条消息只能反馈一次（唯一键约束）。
 */
@Data
@TableName("answer_feedback")
public class AnswerFeedback {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long messageId;
    private Long userId;

    /** 1=点赞 -1=点踩 */
    private Integer score;

    private String comment;

    private LocalDateTime createdAt;
}
