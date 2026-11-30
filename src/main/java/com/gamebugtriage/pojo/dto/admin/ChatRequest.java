package com.gamebugtriage.pojo.dto.admin;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 流式问答请求体 —— {@code POST /chat/stream} 的入参，对应链路 B（跨服务 SSE）的起点。
 *
 * <p>字段由前端以驼峰命名传入，Java 侧在 {@code AgentServiceImpl.chatStream} 里转成下划线后
 * 发给 Python :8000：{@code sessionId→session_id}、{@code question→question}。
 * {@code user_id} 不在本对象里——它由 {@code AgentController.stream} 从 JWT claims 里取，
 * 前端伪造不了。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>collectionName 已废弃</b>：P5 起 Python 侧拆成 search_spec（查分类规范）与
 *       search_cases（查历史案例）两个 tool，各自写死目标库，请求里指定集合名已无意义。
 *       字段保留仅为兼容尚未改动的旧前端，Java 不再读取、也不下传。</li>
 *   <li><b>越权面已消除</b>：改造前 collectionName 由前端直传、Java 与 Python 都不校验访问权，
 *       属于横向越权；现在检索目标由 tool 常量决定，前端传什么都影响不到。</li>
 * </ul>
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
     * 已废弃：改造前是 Milvus 集合名（前端直传、可越权）。
     * P5 起检索目标由 Python 的 search_spec / search_cases 两个 tool 内部固定，
     * 本字段不再被读取，保留只为让旧前端多传一个字段时不报错。
     *
     * @deprecated 无需再传；传了也会被忽略。
     */
    @Deprecated
    private String collectionName;
}
