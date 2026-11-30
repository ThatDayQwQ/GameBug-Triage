package com.gamebugtriage.pojo.dto.admin;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 流式问答请求体 —— {@code POST /chat/stream} 的入参，对应链路 B（跨服务 SSE）的起点。
 *
 * <p>字段由前端以驼峰命名传入，Java 侧在 {@code AgentServiceImpl.chatStream} 里转成下划线后
 * 发给 Python :8000：{@code sessionId→session_id}、{@code question→question}、
 * {@code collectionName→collection_name}。{@code user_id} 不在本对象里——它由
 * {@code AgentController.stream} 从 JWT claims 里取，前端伪造不了。
 *
 * <p><b>关键坑</b>：{@code collectionName} 没有默认值，且 {@code AgentController.stream}
 * 漏了 {@code @Valid}，前端不传该字段时会一路传到 {@code Map.of(...)} 并立即抛 NPE；
 * 该异常发生在返回 {@code Flux} 之前，{@code onErrorResume} 捕获不到，最终落到全局异常处理器
 * 返回 HTTP 200 的 {@code Result.error}，而不是 SSE 的 {@code event=error}。
 * 对比文档入库链路的 {@code DocumentServiceImpl.create} 有 {@code gamebug_spec} 兜底。
 */
@Data
public class ChatRequest {
    /** 会话 ID，前端直传，转下划线为 {@code session_id} 交给 Python 维护多轮上下文；{@code @NotNull} 只校验引用非空 */
    @NotNull
    private String sessionId;
    /** 用户提问原文，前端直传，转下划线为 {@code question}；{@code @NotEmpty} 要求非 null 且非空串 */
    @NotEmpty
    private String question;
    /**
     * Milvus 知识库集合名，向量隔离单位（类比 MySQL 表名），前端直传、转下划线为 {@code collection_name}。
     * 无默认值：前端不传会在下游 {@code Map.of(...)} 触发 NPE（见类级注释）；
     * 且 Java 只校验「是否登录」，从不校验「用户是否有权访问该集合」，Python :8000 也无鉴权 → 横向越权 P0。
     */
    private String collectionName;
}
