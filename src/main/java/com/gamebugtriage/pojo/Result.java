package com.gamebugtriage.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 统一响应包装 —— 全站 Controller 的返回外壳，把业务结果包成 {@code {code, message, data}}。
 *
 * <p>约定：{@code code=0} 成功、{@code code=1} 失败，{@code data} 承载真实业务数据；
 * 登录接口把 JWT token 放在 {@code data} 里返回。
 *
 * <p><b>关键坑</b>：{@code GlobalExceptionHandler} 对所有异常（含参数校验异常）都返回
 * {@code Result.error(...)}，且方法上没标 {@code @ResponseStatus}——即异常也走 HTTP 200 +
 * 响应体 {@code code:1}，前端不能只看 HTTP 状态码判断成败，必须解析 {@code code}。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Result<T> {
    /** 业务状态码：0=成功，1=失败（异常时也是 HTTP 200 + code:1，见类级注释） */
    private Integer code;
    /** 提示文案：成功固定为「操作成功」，失败取异常 {@code e.getMessage()} 或兜底「操作失败」 */
    private String message;
    /** 业务数据载体：成功时放 token / 用户 / 文档等，失败时为 null */
    private T data;

    /**
     * 构造成功响应（带数据），固定 {@code code=0}、{@code message="操作成功"}。
     *
     * @param data 业务数据，如登录时返回的 JWT token、{@code /userinfo} 的 User
     * @param <E>  业务数据类型，独立于 {@code Result<T>} 声明，可静态推断
     * @return {@code code=0} 的 Result 实例
     */
    public static <E> Result<E> success(E data) {
        return new Result<>(0, "操作成功", data);
    }

    /**
     * 构造无数据的成功响应（写操作专用，如注册、更新、改密）。
     *
     * @return {@code code=0, data=null} 的 Result 实例
     */
    public static Result success() {
        return new Result(0, "操作成功", null);
    }

    /**
     * 构造失败响应，固定 {@code code=1}、{@code data=null}；被全局异常处理器和各 Service 复用。
     *
     * @param message 错误文案，来自异常信息或明确的业务提示（如「密码错误」）
     * @return {@code code=1} 的 Result 实例
     */
    public static Result error(String message) {
        return new Result(1, message, null);
    }
}
