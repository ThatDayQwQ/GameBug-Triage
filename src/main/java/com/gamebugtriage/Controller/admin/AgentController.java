package com.gamebugtriage.Controller.admin;

import com.gamebugtriage.Service.common.AgentService;
import com.gamebugtriage.pojo.dto.admin.ChatRequest;
import com.gamebugtriage.utils.ThreadLocalUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * 流式问答入口（链路 B · 跨服务 SSE）· Java 转发层的 Controller。
 *
 * <p>链路：{@code POST /chat/stream} → {@link #stream}（从 JWT 补 userId）→
 * {@link AgentService#chatStream} → WebClient 请求 Python :8000 的 {@code /chat/stream}。
 *
 * <p><b>架构位置</b>：Java(8072) 只做业务与鉴权，AI 生成为 Python(8000) 的能力；本类把 HTTP
 * 请求转成对下游的响应式调用，并把 {@link Flux} 交回容器按 SSE 编码逐帧输出。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>collectionName 前端直传</b>：本类只保证"已登录"（由 UserJwtInterceptor 拦截），
 *       从不校验"用户是否有权访问该 collection"，Python 侧同样裸奔 → 横向越权风险。</li>
 *   <li><b>userId 取自 JWT</b>：{@code user_id} 从 ThreadLocal 的 JWT claims 里取，前端伪造不了，
 *       与 collectionName 形成鲜明对比。</li>
 *   <li><b>Map.of 同步 NPE</b>：本方法<b>漏了 {@code @Valid}</b>，且 {@code ChatRequest.collectionName}
 *       无默认值；前端不传时下游 {@code Map.of(...)} 立即抛 NPE，且发生在返回 Flux <b>之前</b>，
 *       {@code onErrorResume} 捕获不到 → 落到全局异常，返回 HTTP 200 的 {@code Result.error}
 *       而非 SSE 流（对比入库链路有 {@code gamebug_spec} 兜底）。</li>
 *   <li><b>web + webflux 双栈</b>：{@code @RestController} 直接返回 {@link Flux}，依赖 webflux
 *       的响应类型支持，与工程里的 servlet 栈（RestClient）并存。</li>
 * </ul>
 */
@RestController
@RequestMapping("/chat")
public class AgentController {
    /** 转发到 Python 能力层的 Agent 服务（同步入库 + 流式问答两个口子都经它） */
    @Autowired
    private AgentService agentService;

    /**
     * 接收前端流式问答请求，补上 JWT 中的 userId 后转交下游。
     *
     * <p><b>参数来源</b>：{@code sessionId/question/collectionName} 来自前端 JSON 请求体（驼峰命名），
     * {@code userId} 不信任前端，改从 {@link ThreadLocalUtil} 的 JWT claims 中取。
     *
     * <p><b>关键行为</b>：返回 {@link Flux}，由容器按 {@code text/event-stream} 写出；Java 侧是
     * "解码 SSE → 重新编码"，并非字节级透传；驼峰→下划线转换在 AgentServiceImpl 中完成。
     *
     * <p><b>异常/边界</b>：本方法没有 {@code @Valid} 且 collectionName 无默认值，缺省时下游
     * {@code Map.of} 的 NPE 发生在返回 Flux 之前，流内 onErrorResume 兜不住。
     *
     * @param chatRequest 前端请求体（sessionId / question / collectionName，均为驼峰）
     * @return 服务端推送事件流，答题帧与错误帧（event=error）走同一条流
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestBody ChatRequest chatRequest) {
        // 登录拦截器已把 JWT claims 放进 ThreadLocal，这里取出的就是当前请求的用户上下文
        Map<String, Object> claims = ThreadLocalUtil.getThreadLocal();
        // userId 只认 JWT 里的 id：请求体里即便塞了 user_id 也影响不到这里，无法冒充他人
        Integer userId = (Integer) claims.get("id");
        // 透传业务字段并补上 userId；跨服务改名（驼峰→下划线）在 AgentServiceImpl 的 Map.of 里做，
        // 本层只负责原样转发，不做集合访问权校验（越权风险的根源）
        return agentService.chatStream(
                chatRequest.getSessionId(),
                userId,
                chatRequest.getQuestion(),
                chatRequest.getCollectionName()
        );
    }
}
