package com.rag.common;

import lombok.Getter;

/**
 * 业务异常。
 * Service 层校验失败时抛出，由全局异常处理器统一转为友好响应。
 */
@Getter
public class BizException extends RuntimeException {

    /** 业务错误码，默认 400 */
    private final int code;

    public BizException(String message) {
        this(400, message);
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }
}
