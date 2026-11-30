package com.gamebugtriage.Service.impl.admin;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamebugtriage.Service.admin.TicketService;
import com.gamebugtriage.Service.common.AgentService;
import com.gamebugtriage.Service.common.CategoryService;
import com.gamebugtriage.mapper.common.BugTicketMapper;
import com.gamebugtriage.pojo.dto.admin.CaseIndexRequest;
import com.gamebugtriage.pojo.dto.admin.ConfirmRequest;
import com.gamebugtriage.pojo.dto.admin.TicketQuery;
import com.gamebugtriage.pojo.entity.common.BugTicket;
import com.gamebugtriage.pojo.vo.admin.TicketDetailVO;
import com.gamebugtriage.pojo.vo.common.PageVO;
import com.gamebugtriage.utils.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * 工单管理实现 —— 管理端工作台的核心业务逻辑。
 *
 * <p>链路：{@code TicketController} → 本类 → {@code BugTicketMapper} → MySQL；
 * 确认时若发生纠正，再经 {@code AgentService} 跨服务调 Python {@code /index/cases}。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>排序用 SQL 的 CASE WHEN 而非 MySQL 的 {@code FIELD()}</b>：{@code FIELD} 是 MySQL 方言，
 *       换库就废；{@code CASE WHEN} 是标准 SQL，且能让排序在数据库层完成，分页才正确。
 *       如果改成 Java 内存排序，分页会错——只能排当前页，不是全表排序。</li>
 *   <li><b>确认必须用条件更新</b>：{@code .ne(status, "CONFIRMED")} 是防并发重复确认的关键。
 *       两个管理员同时点确认，只有一个 {@code rows=1}，另一个拿到 {@code rows=0} 报错。</li>
 *   <li><b>先改库再调 Python</b>：顺序不能反。若先调 Python 再改库，Python 挂了工单状态没变，
 *       但案例已经回流，数据不一致。</li>
 *   <li><b>案例回流失败不回滚</b>：确认是主操作，回流是增强。Python 挂了只记 warn，
 *       不能让管理员看到"确认失败"。</li>
 * </ul>
 */
@Slf4j
@Service
public class TicketServiceImpl extends ServiceImpl<BugTicketMapper, BugTicket> implements TicketService {

    /** JSON 序列化：把三个 JSON 字符串字段解析成数组 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 分类服务：确认时校验 code 是否启用 */
    @Autowired
    private CategoryService categoryService;

    /** Agent 服务：纠正时把案例回流进 Python 案例库 */
    @Autowired
    private AgentService agentService;

    /**
     * 分页查询工单列表。
     *
     * <p><b>参数来源</b>：Controller 绑定的 query string（status/priority/keyword/page/size）。
     *
     * <p><b>关键行为</b>：
     * <ol>
     *   <li>三个筛选条件按「有值才加」动态拼；keyword 用 OR 匹配三列；</li>
     *   <li>排序：优先级 HIGH→NORMAL→LOW 用 CASE WHEN 映射成数字后升序，
     *       同优先级按 create_time 倒序；</li>
     *   <li>分页由 MyBatis-Plus 插件下推 LIMIT。</li>
     * </ol>
     *
     * <p><b>异常/边界</b>：page/size 为 null 时用默认值 1/10；size 上限由插件 maxLimit=500 兜底。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    @Override
    public PageVO<BugTicket> page(TicketQuery query) {
        int current = query.getPage() == null || query.getPage() < 1 ? 1 : query.getPage();
        int size = query.getSize() == null || query.getSize() < 1 ? 10 : query.getSize();

        Page<BugTicket> page = new Page<>(current, size);
        // 排序用 CASE WHEN 把优先级映射成数字：HIGH=0 < NORMAL=1 < LOW=2，
        // 未设置优先级（null）排最后。标准 SQL，不依赖 MySQL 的 FIELD() 方言。
        // 必须放在 SQL 层：若改成 Java 内存排序，分页只会排当前页而非全表，结果错误。
        String orderSql = "CASE review_priority WHEN 'HIGH' THEN 0 WHEN 'NORMAL' THEN 1 "
                + "WHEN 'LOW' THEN 2 ELSE 3 END ASC, create_time DESC";

        Page<BugTicket> result = lambdaQuery()
                .eq(StringUtils.hasText(query.getStatus()), BugTicket::getStatus, query.getStatus())
                .eq(StringUtils.hasText(query.getPriority()), BugTicket::getReviewPriority, query.getPriority())
                // keyword 用 and(...or...) 包一层，避免 OR 打散上面的 AND 条件
                .and(StringUtils.hasText(query.getKeyword()), w -> w
                        .like(BugTicket::getTicketNo, query.getKeyword())
                        .or().like(BugTicket::getTitle, query.getKeyword())
                        .or().like(BugTicket::getContent, query.getKeyword()))
                .last("ORDER BY " + orderSql)
                .page(page);

        log.info("工单列表查询 - status={}, priority={}, keyword={}, total={}",
                query.getStatus(), query.getPriority(), query.getKeyword(), result.getTotal());
        return PageVO.of(result);
    }

    /**
     * 查询工单详情，把三个 JSON 字符串字段解析成数组。
     *
     * <p><b>参数来源</b>：Controller 的 path 变量 id。
     *
     * <p><b>关键行为</b>：{@code selectById} 拿实体后，用 {@code ObjectMapper.readValue}
     * 把 attachments/candidates/evidence 三个 JSON 串转成 VO 内部类列表。
     * 解析失败不抛异常，返回空列表——历史脏数据不应让详情页打不开。
     *
     * <p><b>异常/边界</b>：工单不存在抛 {@code BusinessException}。
     *
     * @param id 工单主键
     * @return 详情 VO
     */
    @Override
    public TicketDetailVO detail(Long id) {
        BugTicket ticket = baseMapper.selectById(id);
        if (ticket == null) {
            throw new BusinessException("工单不存在");
        }

        TicketDetailVO vo = new TicketDetailVO();
        vo.setTicket(ticket);
        vo.setAttachments(readList(ticket.getAttachmentsJson(), TicketDetailVO.Attachment.class));
        vo.setCandidates(readList(ticket.getCandidatesJson(), TicketDetailVO.Candidate.class));
        vo.setEvidence(readList(ticket.getEvidenceJson(), TicketDetailVO.Evidence.class));
        return vo;
    }

    /**
     * 确认工单：写最终分类 + 确认人 + 确认时间，纠正时回流案例。
     *
     * <p><b>参数来源</b>：id 来自 path；adminId 来自 JWT claims（前端伪造不了）；
     * categoryCode/note 来自请求体。
     *
     * <p><b>关键行为</b>（顺序不能变）：
     * <ol>
     *   <li>校验分类存在且启用——防止把停用 code 写进工单；</li>
     *   <li>查工单，拿到 {@code ai_category_code} 用于后面判断是否「纠正」；</li>
     *   <li>条件更新：{@code .ne(status,"CONFIRMED")} 保证只有未确认的能更新，
     *       {@code rows==0} 说明已被别人确认；</li>
     *   <li>先改库成功，再判断是否纠正；纠正才调 Python 回流，失败只记 warn。</li>
     * </ol>
     *
     * <p><b>异常/边界</b>：分类停用 / 工单不存在 / 已被确认 → {@code BusinessException}；
     * Python 回流失败<b>不抛异常</b>，只记日志（确认是主操作，不能被增强操作拖累）。
     *
     * @param id 工单主键
     * @param adminId 当前管理员 id（JWT claims）
     * @param request 确认请求
     */
    @Override
    public void confirm(Long id, Long adminId, ConfirmRequest request) {
        // ① 校验分类：停用的 code 不能写进工单，否则管理台映射不出分类名
        if (!categoryService.isActive(request.getCategoryCode())) {
            throw new BusinessException("分类不存在或已停用");
        }

        // ② 先查工单：需要 ai_category_code 判断是否「纠正」，也需要 ticketNo 拼 case_id
        BugTicket ticket = baseMapper.selectById(id);
        if (ticket == null) {
            throw new BusinessException("工单不存在");
        }

        // ③ 条件更新：.ne(status, CONFIRMED) 是防并发重复确认的关键。
        //    两个管理员同时确认，只有一个 rows=1，另一个 rows=0 拿到「已被确认」。
        int rows = baseMapper.update(null, Wrappers.<BugTicket>lambdaUpdate()
                .set(BugTicket::getFinalCategoryCode, request.getCategoryCode())
                .set(BugTicket::getConfirmedBy, adminId)
                .set(BugTicket::getConfirmedAt, LocalDateTime.now())
                .set(BugTicket::getAdminNote, request.getNote())
                .set(BugTicket::getStatus, "CONFIRMED")
                .set(BugTicket::getUpdateTime, LocalDateTime.now())
                .eq(BugTicket::getId, id)
                .ne(BugTicket::getStatus, "CONFIRMED"));
        if (rows == 0) {
            throw new BusinessException("工单已被其他管理员确认");
        }
        log.info("工单确认成功 - id={}, adminId={}, category={}", id, adminId, request.getCategoryCode());

        // ④ 纠正才回流案例：管理员采纳 AI 建议说明 AI 判对了，没必要重复灌案例。
        //    注意 ai_category_code 为 null（AI 降级）时，任何选择都算纠正——
        //    这是人工兜底数据反哺知识库的入口。
        if (!request.getCategoryCode().equals(ticket.getAiCategoryCode())) {
            try {
                agentService.indexCase(buildCaseRequest(ticket, request.getCategoryCode()));
                log.info("案例回流成功 - ticketNo={}, category={}", ticket.getTicketNo(), request.getCategoryCode());
            } catch (Exception e) {
                // 只记日志，绝不回滚确认：工单状态已落库，Python 挂了不影响管理员操作
                log.warn("案例回流失败（不影响确认结果） ticketNo={}", ticket.getTicketNo(), e);
            }
        }
    }

    /**
     * 组装案例回流请求：把工单原文 + 管理员最终分类打包成 Python 要的结构。
     *
     * @param ticket 工单实体（提供原文与玩家自报分类）
     * @param finalCategoryCode 管理员最终确认的分类
     * @return 案例回流入参
     */
    private CaseIndexRequest buildCaseRequest(BugTicket ticket, String finalCategoryCode) {
        CaseIndexRequest req = new CaseIndexRequest();
        req.setTicketNo(ticket.getTicketNo());
        req.setTitle(ticket.getTitle());
        req.setContent(ticket.getContent());
        req.setPlatform(ticket.getPlatform());
        req.setAppVersion(ticket.getAppVersion());
        req.setCategoryCode(finalCategoryCode);
        req.setPlayerCategoryCode(ticket.getPlayerCategoryCode());
        return req;
    }

    /**
     * 把 JSON 字符串解析成指定类型的列表。
     *
     * <p><b>关键行为</b>：null / 空串 / 解析失败都返回空列表，不抛异常——
     * 历史脏数据（比如手工改库改坏了 JSON）不应让详情页 500。
     *
     * @param json 存库的 JSON 字符串，可为 null
     * @param clazz 目标元素类型
     * @param <T> 元素类型
     * @return 解析出的列表；无法解析时返回空列表
     */
    private <T> List<T> readList(String json, Class<T> clazz) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            T[] arr = objectMapper.readValue(json, objectMapper.getTypeFactory()
                    .constructArrayType(clazz));
            return Arrays.asList(arr);
        } catch (Exception e) {
            log.warn("JSON 解析失败，返回空列表: {}", json, e);
            return List.of();
        }
    }
}
