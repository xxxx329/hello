package com.shiguang.takeout.common;

import lombok.Getter;

/**
 * 统一状态码枚举
 *
 * 全项目用到的状态码集中在这里定义，Service、Controller、全局异常处理器
 * 都引用枚举项（比如 ResultCode.PASSWORD_ERROR），不在代码里写裸数字。
 *
 * 约定：
 *   200    成功
 *   400    参数错误（必填为空、格式不对）
 *   4001   账号或密码错误
 *   401    未登录 / 登录已失效，前端据此跳回登录页
 *   5000   其他业务异常（账号禁用、验证码错、重名……），msg 里放具体原因
 */
@Getter
public enum ResultCode {

    SUCCESS(200, "操作成功"),
    PARAM_ERROR(400, "参数错误"),
    PASSWORD_ERROR(4001, "账号或密码错误"),
    UNAUTHORIZED(401, "未登录或登录已失效"),
    BUSINESS_ERROR(5000, "业务异常");

    private final Integer code;
    private final String msg;

    ResultCode(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }
}
