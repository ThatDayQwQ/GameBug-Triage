package com.gamebugtriage.config;


import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;

/**
 * 跨服务 HTTP 客户端配置 · web + webflux 双栈的装配点。
 *
 * <p>同一个 {@code agent.base-url} 装配出两个客户端：{@link RestClient} 属于 servlet 栈，
 * 供 AgentServiceImpl.ingestDocument / triage 同步阻塞调用 Python；{@link WebClient} 属于
 * reactive 栈，供 AgentServiceImpl.chatStream 收 SSE 流（返回 {@code Flux}）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>web + webflux 双栈并存</b>：两个客户端不为互斥关系，而是按链路分工；工程同时依赖
 *       servlet 容器与 webflux 的响应类型（{@code @RestController} 返回 {@code Flux}）。</li>
 *   <li><b>agent.base-url</b>：配置为 Python 能力层地址，硬编码默认值 {@code http://127.0.0.1:8000/}；
 *       两个客户端共用它，baseUrl 末尾的 " / " 与调用处相对 URI 拼接（如 {@code documents/ingest}）。</li>
 *   <li><b>RestClient 必须显式配超时</b>：不配时底层默认超时很短，而分诊要跑「混合检索 + rerank +
 *       LLM」，实测 10~15 秒；P3 联调就踩过这个坑——Python 侧分诊成功（日志 degraded=False），
 *       Java 侧却提前断开报 {@code I/O error ... : null}，工单被错误降级。
 *       这里把连接超时设 3s、读取超时设 120s，给足 LLM 生成时间。</li>
 *   <li><b>maxInMemorySize=16MB</b>：只加在 WebClient 上，抬高反应式编解码的内存上限以容纳
 *      较大的流式/响应体；RestClient 侧未做同样设置。</li>
 * </ul>
 */
@Configuration
public class AgentConfig {
    /** Python 能力层地址，来自配置 agent.base-url（默认硬编码 http://127.0.0.1:8000/） */
    @Value("${agent.base-url}")
    private String baseUrl;

    /**
     * 装配 servlet 栈的同步客户端，用于文档入库、工单分诊等阻塞调用。
     *
     * <p><b>关键行为</b>：显式设置连接 3s / 读取 120s。读取超时必须足够大——
     * 分诊链路含 Milvus 检索 + rerank + LLM 生成，实测单次 10~15 秒。
     *
     * @return 以 {@link #baseUrl} 为前缀、带超时配置的 {@link RestClient}
     */
    @Bean
    public RestClient agentRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(120));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    /**
     * 装配 reactive 栈的异步客户端，用于流式问答（SSE）。
     *
     * @return 以 {@link #baseUrl} 为前缀、放宽内存上限的 {@link WebClient}
     */
    @Bean
    public WebClient agentWebClient() {
        return WebClient.builder()
                .baseUrl(baseUrl)
                // 抬高编解码内存上限到 16MB，避免大响应体触发 DataBufferLimitException
                .codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(16 * 1024 * 1024))
                .build();
    }
}
