package com.gamebugtriage.Service.common;

import com.gamebugtriage.pojo.dto.admin.CaseIndexRequest;
import com.gamebugtriage.pojo.dto.common.TriageRequest;
import com.gamebugtriage.pojo.vo.common.TriageResponse;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

/**
 * Agent 能力契约：文档同步入库 + 流式问答，两个方法的实现都在
 * {@code Service.impl.common.AgentServiceImpl} 里通过"转发到 Python :8000"完成。
 *
 * <p><b>架构位置</b>：Java(8072) 是业务/转发层，AI 能力（LangGraph/Milvus/向量化）在 Python(8000)。
 * 本接口是 Controller 与"跨服务调用实现"之间的抽象，便于替换实现或测试。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>collectionName 越权</b>：由前端直传，接口签名上无任何"归属校验"语义，
 *       权限模型完全缺失（Python 侧同样裸奔）。</li>
 *   <li><b>两种 HTTP 客户端并存</b>：入库走 servlet 栈的 {@code RestClient}（同步阻塞），
 *       问答走 reactive 栈的 {@code WebClient}（返回 {@link Flux}），即 web + webflux 双栈。</li>
 * </ul>
 */
public interface AgentService {
    /**
     * 同步请求 Python 对已上传的文档做分块与向量化入库。
     *
     * <p><b>参数来源</b>：由 DocumentServiceImpl 在 OSS 上传 + MySQL 插入后传入；
     * {@code docId} 是自增主键回填的文档 id，{@code collectionName} 由前端直传（空已被兜底为 gamebug_spec）。
     *
     * <p><b>关键行为</b>：用 RestClient 阻塞等待下游返回，成功时取 {@code chunk_count} 供上层回写
     * {@code status=1}，失败返回 null（上层回写 status=2）。
     *
     * <p><b>异常/边界</b>：调用异常被包装成 {@code BusinessException} 抛出；由于整条入库链路无事务、
     * 无补偿，异常时会留下 {@code status=0} 僵尸记录 + OSS 孤儿对象。
     *
     * @param docId 文档主键（MySQL 自增回填）
     * @param fileUrl OSS 公网直链
     * @param fileName 原始文件名
     * @param fileType 文件扩展名（不含点）
     * @param collectionName 目标集合名，前端直传、未校验访问权
     * @return 分块数 chunk_count；下游失败或返回 success=false 时为 null
     */
    Integer ingestDocument(Long docId,String fileUrl,String fileName,String fileType,String collectionName);

    /**
     * 发起一次流式问答，返回 SSE 事件流。
     *
     * <p><b>参数来源</b>：{@code sessionId/question/collectionName} 来自前端（驼峰），
     * {@code userId} 由 Controller 从 JWT claims 中补入，前端伪造不了。
     *
     * <p><b>关键行为</b>：WebClient POST Python {@code /chat/stream}，把响应体按
     * {@link ServerSentEvent}{@code <String>} 解码成 {@link Flux}；Java 侧"解码 SSE →
     * 重新编码"，不是字节级透传；跨服务字段由驼峰转下划线在 impl 中完成。
     *
     * <p><b>异常/边界</b>：下游异常经 {@code onErrorResume} 转成 {@code event=error} 帧返回，
     * 但该兜底只覆盖流内错误——若 collectionName 为 null 触发 {@code Map.of} NPE，发生在
     * 返回 Flux 之前，此处兜不住。
     *
     * @param sessionId 会话 id，前端直传
     * @param userId 当前登录用户 id，取自 JWT
     * @param question 用户问题，前端直传
     * @param collectionName 目标集合名，前端直传、未校验访问权
     * @return SSE 事件流，答题帧与错误帧混在同一条流里
     */
    Flux<ServerSentEvent<String>> chatStream(String sessionId,Integer userId,String question,String collectionName);

    /**
     * 同步请求 Python 对一条工单做 AI 分诊。
     *
     * <p><b>参数来源</b>：由 {@code FeedbackServiceImpl} 组装——工单文本 + 玩家自报分类 +
     * 从 MySQL 查出的全量启用分类 + taxonomyVersion。
     *
     * <p><b>关键行为</b>：RestClient 阻塞 POST Python {@code /triage}，返回建议分类、
     * 置信度、候选与证据；Python 侧 P2 阶段尚未实现（P3 补），本期调用会失败并由
     * FeedbackServiceImpl catch 后降级转人工。
     *
     * <p><b>异常/边界</b>：任何异常（连接失败 / 超时 / Python 未实现）包装成 BusinessException 抛出，
     * 由调用方降级处理，不阻断工单提交。
     *
     * @param request 分诊请求 DTO
     * @return 分诊建议；调用失败抛异常
     */
    TriageResponse triage(TriageRequest request);

    /**
     * 请求 Python 把「管理员纠正后的案例」回流进案例库（越用越准的闭环）。
     *
     * <p><b>参数来源</b>：由 {@code TicketServiceImpl.confirm} 在「管理员最终分类 ≠ AI 建议分类」
     * 时组装——工单原文 + 管理员最终分类 + 玩家自报分类。
     *
     * <p><b>关键行为</b>：RestClient 阻塞 POST Python {@code /index/cases}，Python 侧按
     * {@code case_id = "ticket_" + ticketNo} upsert（同工单多次纠正只覆盖一条），
     * 并清掉 BM25 缓存让新案例立刻可被关键词通道检索到。
     *
     * <p><b>异常/边界</b>：调用失败抛 {@code BusinessException}；调用方必须 catch 并只记日志，
     * <b>不能因为案例回流失败就回滚工单确认</b>——确认是主操作，回流是增强操作。
     *
     * @param request 案例回流入参
     */
    void indexCase(CaseIndexRequest request);

}
