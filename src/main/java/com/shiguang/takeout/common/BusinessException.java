package com.shiguang.takeout.common;

/**
 * 业务异常
 *
 * 用法：service 层发现业务规则不满足时，直接 throw new BusinessException("验证码不正确")。
 * 也可以带上状态码：throw new BusinessException(ResultCode.PASSWORD_ERROR, "账号或密码错误")。
 * 不用写 try-catch —— 由 GlobalExceptionHandler 统一捕获并转成 Result。
 *
 * 好处：业务代码只关心「什么时候该拦、属于哪类错误」，不关心「怎么返回给前端」。
 */
public class BusinessException extends RuntimeException {

    private final Integer code;

    /** 不带状态码的业务异常，默认归为 5000 */
    public BusinessException(String message) {
        this(ResultCode.BUSINESS_ERROR.getCode(), message);
    }

    public BusinessException(ResultCode resultCode) {
        this(resultCode.getCode(), resultCode.getMsg());
    }

    public BusinessException(ResultCode resultCode, String message) {
        this(resultCode.getCode(), message);
    }

    public BusinessException(Integer code, String message) {
        super(message);
        this.code = code;
    }

    public Integer getCode() {
        return code;
    }
}
