package com.gamebugtriage.utils;

/**
 * 业务异常 —— Service 层用来抛出「预期内的失败」，与系统异常区分开。
 *
 * <p>典型用法：{@code DocumentServiceImpl.create} 捕获 OSS 上传 / Python ingest 的任何异常后，
 * 统一 {@code throw new BusinessException(e.getMessage())}；{@code AgentServiceImpl} 也用它包装
 * 跨服务调用失败。异常只携带 message，不携带业务错误码。
 *
 * <p><b>关键坑</b>：{@code GlobalExceptionHandler} 为它注册了专用 handler，看似会给出不同响应，
 * 但两个分支都统一走 {@code Result.error(...)} → 对外仍是 HTTP 200 + {@code code:1}，
 * 调用方无法从状态码区分「业务失败」和「系统异常」。而且 message 可能直接来自底层异常
 * （OSS / HTTP 错误详情），未脱敏就回显给前端。
 */
public class BusinessException extends RuntimeException {
    /**
     * 构造业务异常。
     *
     * @param message 业务提示语，会被 {@code GlobalExceptionHandler.handleBusinessExeption} 原样放进 {@code Result.message}
     */
    public BusinessException(String message) {
        super(message);
    }
}
