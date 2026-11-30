package com.gamebugtriage.exception;

import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.utils.BusinessException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理器 —— {@code @RestControllerAdvice} 横跨所有 Controller，把异常收敛成 {@link Result}。
 *
 * <p><b>关键坑：全局异常一刀切</b>：{@code @ExceptionHandler(Exception.class)} 把任何异常都吞成
 * HTTP 200 + 响应体 {@code code:1}——包括本该是 400 的参数校验异常、500 的系统异常。
 * 前端只看 HTTP 状态码会误判为成功，必须解析 body 里的 {@code code}；同时
 * {@code e.printStackTrace()} 直接打到标准错误流，没走 SLF4J，日志系统收集不到。
 *
 * <p>{@link BusinessException} 另有专用 handler：Spring 按「最匹配」原则选处理器，
 * 业务异常仍走专用分支（返回原始 message），不会被上面的 Exception 分支抢走。
 * 但两个分支都返回 {@code Result.error(...)}，对外表现一致，调用方无法区分异常类别。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    /**
     * 兜底异常处理：捕获一切未被更具体 handler 匹配的异常。
     *
     * @param e 异常实例，{@code message} 为空时用「操作失败」兜底
     * @return {@code code=1} 的 Result；HTTP 状态码仍是 200（方法未标 {@code @ResponseStatus}）
     */
    @ExceptionHandler(Exception.class)
    public Result handleException(Exception e) {
        // 坑：printStackTrace 打到 stderr，没走日志框架（对比 UserServiceImpl 的 @Slf4j）
        e.printStackTrace();
        // message 为空（如 NPE、主动抛的空 RuntimeException）时兜底「操作失败」
        return Result.error(StringUtils.hasLength(e.getMessage()) ? e.getMessage() : "操作失败");
    }

    /**
     * 业务异常专用处理：Service 层主动抛出的预期失败（如「调用python文档入库失败：...」）。
     *
     * <p>虽然 {@code Exception.class} 也能匹配，但 Spring 选最具体的 handler，故本方法优先。
     *
     * @param e 携带业务提示语的业务异常
     * @return {@code code=1, message=e.getMessage()} 的 Result
     */
    @ExceptionHandler(BusinessException.class)
    public Result handleBusinessExeption(BusinessException e){
        return Result.error(e.getMessage());
    }
}
