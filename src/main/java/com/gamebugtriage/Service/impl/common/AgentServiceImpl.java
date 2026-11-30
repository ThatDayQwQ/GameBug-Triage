package com.gamebugtriage.Service.impl.common;

import com.gamebugtriage.Service.common.AgentService;
import com.gamebugtriage.pojo.dto.admin.CaseIndexRequest;
import com.gamebugtriage.pojo.dto.common.TriageRequest;
import com.gamebugtriage.pojo.vo.common.TriageResponse;
import com.gamebugtriage.utils.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;

import java.util.Map;


/**
 * Agent 能力的跨服务转发实现：把 Java 侧请求转成对 Python :8000 的 HTTP 调用。
 *
 * <p><b>架构位置</b>：Java(8072) 是业务/转发层，AI 能力在 Python(8000)。本类是链路 A
 * （文档入库）尾段与链路 B（流式问答）的 HTTP 出口，两个方法分别对应两条链路。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>web + webflux 双栈</b>：{@link RestClient}（servlet 栈，同步阻塞）用于入库，
 *       {@link WebClient}（reactive 栈，返回 {@link Flux}）用于流式问答，二者并存。</li>
 *   <li><b>Map.of 同步 NPE</b>：两个方法都用 {@code Map.of(...)} 组 body；{@code collectionName}
 *       等字段为 null 时会立即抛 NPE。chatStream 里该 NPE 发生在返回 Flux <b>之前</b>，
 *       {@code onErrorResume} 捕获不到（AgentController.stream 漏了 {@code @Valid} 是根因）。</li>
 *   <li><b>驼峰→下划线转换</b>：前端/Java 用驼峰（sessionId/collectionName），Python 用下划线
 *       （session_id/collection_name），转换就发生在下面两个 Map.of 的键名里。</li>
 *   <li><b>collectionName 越权</b>：直接转给 Python，Java 与 Python 都不校验用户是否有权访问该集合。</li>
 * </ul>
 */
@Service
public class AgentServiceImpl implements AgentService {

    /** servlet 栈的同步 HTTP 客户端，用于文档入库（阻塞等 chunk_count） */
    @Autowired
    private RestClient restClient;

    /** reactive 栈的异步 HTTP 客户端，用于流式问答（返回 Flux<SSE>） */
    @Autowired
    private WebClient webClient;

    /**
     * 同步请求 Python 对文档做分块与向量化入库。
     *
     * <p><b>参数来源</b>：DocumentServiceImpl 在 OSS 上传 + MySQL 插入 status=0 后传入；
     * {@code collectionName} 前端直传、已被上层兜底为 gamebug_spec。
     *
     * <p><b>关键行为</b>：用 RestClient 阻塞 POST {@code documents/ingest}，从响应 JSON 取
     * {@code chunk_count} 返回；{@code success!=true} 时返回 null，由上层回写 status=2。
     *
     * <p><b>异常/边界</b>：任何异常（含 {@code Map.of} 的 NPE、HTTP 错误）都包装成
     * {@code BusinessException} 抛出；由于入库链路无事务/无补偿，异常会留 status=0 僵尸记录。
     */
    @Override
    public Integer ingestDocument(Long docId, String fileUrl, String fileName, String fileType, String collectionName) {
        try {
            // 组下游请求体：键名用下划线，完成 Java 驼峰 → Python 下划线的转换
            // 注意 Map.of 拒绝 null：collectionName 等若为空会在此立即抛 NPE（这里由上层兜底过）
            Map<String, Object> body = Map.of(
                    "doc_id", docId,
                    "file_url", fileUrl,
                    "file_name", fileName,
                    "file_type", fileType,
                    "collection_name", collectionName
            );
            // 同步 POST：RestClient 是 servlet 栈，调用线程阻塞等待 Python 返回，直到入库完成
            Map response = restClient.post()
                    .uri("documents/ingest")
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            // Python 以 {success, chunk_count} 应答；只有 success=true 才认 chunk_count
            if (response != null && Boolean.TRUE.equals(response.get("success"))) {
                return (Integer) response.get("chunk_count");
            }
            // success 非 true 或响应为空 → 返回 null，上层据此回写 status=2（入库失败）
            return null;
        } catch (Exception e) {
            // 吞掉所有异常并转成业务异常：调用方（DocumentServiceImpl）再包一层后向上抛
            throw new BusinessException("调用python文档入库失败：" + e.getMessage());
        }
    }

    /**
     * 发起流式问答，返回 SSE 事件流（链路 B 的 HTTP 出口）。
     *
     * <p><b>参数来源</b>：{@code sessionId/question/collectionName} 来自前端（驼峰），
     * {@code userId} 由 Controller 从 JWT 取，前端伪造不了。
     *
     * <p><b>关键行为</b>：WebClient POST Python {@code /chat/stream}，收
     * {@code Flux<ServerSentEvent<String>>}；Java 是"解码 SSE → 重新编码"，非字节级透传。
     *
     * <p><b>异常/边界</b>：{@code onErrorResume} 把流内错误转成 {@code event=error} 帧；
     * 但 {@code Map.of} 的 NPE 若因 collectionName 为 null 而发生，出现在返回 Flux 之前，
     * 不在该兜底范围内。
     */
    @Override
    public Flux<ServerSentEvent<String>> chatStream(String sessionId, Integer userId, String question, String collectionName) {
        // 组下游 body：下划线键名 + 驼峰值转换；user_id 来自 JWT，前端无法冒充
        // 同 Map.of：collectionName 为 null 会在此抛 NPE，且发生在方法返回 Flux 之前
        Map<String, Object> body = Map.of(
                "session_id", sessionId,
                "user_id", userId,
                "question", question,
                "collection_name", collectionName
        );
        // 声明式地组装响应式调用：此刻并未真正发请求，订阅后才由 WebClient 发出
        return webClient.post()
                .uri("chat/stream")
                .contentType(MediaType.APPLICATION_JSON)
                // 告诉 Python 以 SSE 格式响应
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(body)
                .retrieve()
                // 把响应体逐帧解码成 ServerSentEvent<String>；泛型靠 ParameterizedTypeReference 保留
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                })
                .onErrorResume(e -> {
                    // 流内错误（连接失败/下游 5xx 等）转成一帧 event=error，前端能按 SSE 解析
                    // 注意：这里兜不住上面的 Map.of NPE——那个异常在返回 Flux 之前就抛了
                    return Flux.just(ServerSentEvent.<String>builder()
                            .event("error")
                            .data("调用python接口失败：" + e.getMessage())
                            .build());
                });
    }

    /**
     * 同步请求 Python 对一条工单做 AI 分诊。
     *
     * <p><b>参数来源</b>：FeedbackServiceImpl 组装的 {@link TriageRequest}（工单文本 + 全量分类 + 版本号）。
     *
     * <p><b>关键行为</b>：RestClient 阻塞 POST Python {@code /triage}，直接把 DTO 作为 body
     * （驼峰字段，与 Python 对齐），响应反序列化成 {@link TriageResponse}。
     * 用 DTO 而非 Map.of，避免 null 触发 NPE。
     *
     * <p><b>异常/边界</b>：Python :8000 未实现 /triage（P3 才补）时连接失败抛异常，
     * 由 FeedbackServiceImpl catch 后降级转人工，不阻断工单提交。
     *
     * @param request 分诊请求 DTO
     * @return 分诊建议
     */
    @Override
    public TriageResponse triage(TriageRequest request) {
        try {
            TriageResponse response = restClient.post()
                    .uri("triage")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(TriageResponse.class);
            if (response == null) {
                throw new BusinessException("分诊返回为空");
            }
            return response;
        } catch (Exception e) {
            throw new BusinessException("调用python分诊失败：" + e.getMessage());
        }
    }

    /**
     * 请求 Python 把纠正后的案例回流进案例库。
     *
     * <p><b>参数来源</b>：TicketServiceImpl.confirm 在「最终分类 ≠ AI 建议」时组装。
     *
     * <p><b>关键行为</b>：RestClient 阻塞 POST Python {@code /index/cases}，Python 侧
     * upsert（case_id=ticket_工单号）并清 BM25 缓存。返回体只含 success/caseId，Java 不解析。
     *
     * <p><b>异常/边界</b>：任何失败都包装成 BusinessException 抛出；<b>调用方必须 catch</b>
     * 并只记日志——工单确认已经落库，不能因回流失败而回滚。
     *
     * @param request 案例回流入参
     */
    @Override
    public void indexCase(CaseIndexRequest request) {
        try {
            restClient.post()
                    .uri("index/cases")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            throw new BusinessException("案例回流失败：" + e.getMessage());
        }
    }
}
