package com.gamebugtriage.Service.impl.user;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamebugtriage.Service.common.AgentService;
import com.gamebugtriage.Service.common.CategoryService;
import com.gamebugtriage.Service.user.FeedbackService;
import com.gamebugtriage.mapper.common.BugTicketMapper;
import com.gamebugtriage.pojo.dto.common.TriageRequest;
import com.gamebugtriage.pojo.dto.user.FeedbackForm;
import com.gamebugtriage.pojo.entity.common.BugCategory;
import com.gamebugtriage.pojo.entity.common.BugTicket;
import com.gamebugtriage.pojo.vo.common.TriageResponse;
import com.gamebugtriage.utils.BusinessException;
import com.gamebugtriage.utils.FileStorageUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 玩家反馈提交实现 —— P2 最复杂的写链路。
 *
 * <p>链路：{@code POST /user/feedback} → {@link #submit} →
 * ① FileStorageUtil 附件落本地 → ② ticketNo 生成 → ③ insert PENDING →
 * ④ 查分类 + 同步调 Python /triage → ⑤ 回写 AI 字段 + PENDING_REVIEW。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>不要加 {@code @Transactional}</b>：AI 调用可能几十秒，事务会占住数据库连接；
 *       先 insert（自动提交）再 update 即可；</li>
 *   <li><b>分诊失败必须降级不丢单</b>：Python 挂了 / 未实现 / 超时都要 catch，
 *       status 照常推到 PENDING_REVIEW，degraded=1、priority=HIGH，管理台标红；</li>
 *   <li><b>附件保存失败直接拒绝</b>：在 insert 之前做，失败就不落工单，避免脏数据；</li>
 *   <li><b>ticketNo 用 Redis INCR</b>：按日期生成 TyyyyMMddNNNN，天然防并发重复。</li>
 * </ul>
 */
@Slf4j
@Service
public class FeedbackServiceImpl extends ServiceImpl<BugTicketMapper, BugTicket> implements FeedbackService {

    // BASIC_ISO_DATE 输出 8 位紧凑日期（如 20261130）；不要手写 YYYY/DD，那是"周历年/年内天数"语义，会得到错误工单号
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.BASIC_ISO_DATE;

    /** 附件存储：校验扩展名 + UUID + 写本地 ./uploads */
    @Autowired
    private FileStorageUtil fileStorageUtil;

    /** 分类服务：查 active=1 的分类整批进分诊请求 + 读 taxonomyVersion */
    @Autowired
    private CategoryService categoryService;

    /** Agent 服务：同步调 Python /triage */
    @Autowired
    private AgentService agentService;

    /** Redis：生成当日工单号 INCR ticket:seq:yyyyMMdd */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /** JSON 序列化：把附件/候选/证据对象转成存库的 TEXT 字段 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 提交反馈：附件落盘 → 落库 → 同步分诊 → 回写。
     *
     * <p><b>参数来源</b>：userId 取自 JWT claims（前端伪造不了）；form 来自 multipart 表单。
     *
     * <p><b>关键行为</b>：
     * <ol>
     *   <li>必填校验（title/content/platform/appVersion/categoryCode）；</li>
     *   <li>附件落本地，失败直接抛异常；</li>
     *   <li>生成 ticketNo，insert 一条 PENDING 工单（先落库保底）；</li>
     *   <li>组装 TriageRequest（全量启用分类 + 版本号），同步调 agentService.triage；</li>
     *   <li>成功写 AI 字段 + NORMAL 优先级；失败写 degraded=1 + HIGH；</li>
     *   <li>无论成败都 update 成 PENDING_REVIEW。</li>
     * </ol>
     *
     * <p><b>异常/边界</b>：必填缺失 / 附件非法 / 写库失败抛 {@code BusinessException}；
     * 分诊失败只记日志不抛出，工单照常提交。
     *
     * @param userId 玩家 id（JWT）
     * @param form 反馈表单
     * @return {ticketNo, status}
     */
    @Override
    public Map<String, Object> submit(Integer userId, FeedbackForm form) {
        // 1. 必填校验：手写中文提示，不用 @Validated（全局处理器会吞成 code:1 丢信息）
        validate(form);

        // 2. 附件落本地：放在 insert 之前，失败就不落工单，避免脏数据
        List<Map<String, String>> attachments = fileStorageUtil.saveAll(form.getAttachments());

        // 3. 生成工单号并落 PENDING：先落库保底，后面 AI 挂了工单也在
        BugTicket ticket = new BugTicket();
        ticket.setTicketNo(nextTicketNo());
        ticket.setUserId(userId);
        ticket.setTitle(form.getTitle());
        ticket.setContent(form.getContent());
        ticket.setPlatform(form.getPlatform());
        ticket.setAppVersion(form.getAppVersion());
        ticket.setPlayerCategoryCode(form.getPlayerCategoryCode());
        ticket.setAttachmentsJson(toJson(attachments));
        ticket.setStatus("PENDING");
        ticket.setDegraded(0);
        LocalDateTime now = LocalDateTime.now();
        ticket.setCreateTime(now);
        ticket.setUpdateTime(now);
        baseMapper.insert(ticket);

        // 4. 同步分诊：失败也把状态推到 PENDING_REVIEW，绝不丢单
        try {
            TriageRequest request = buildTriageRequest(ticket);
            TriageResponse ai = agentService.triage(request);
            // 把请求里用的分类版本一起写回，作为工单快照（降级时保持 null）
            fillAiFields(ticket, ai, request.getTaxonomyVersion());
            ticket.setStatus("PENDING_REVIEW");
        } catch (Exception e) {
            log.warn("分诊失败，转人工队列 ticket={}", ticket.getTicketNo(), e);
            ticket.setStatus("PENDING_REVIEW");
            ticket.setDegraded(1);
            ticket.setReviewPriority("HIGH");   // 管理台标红，优先人工看
        }

        // 5. 回写最终状态（先 insert 再 update，不加事务）
        ticket.setUpdateTime(LocalDateTime.now());
        baseMapper.updateById(ticket);

        Map<String, Object> result = new HashMap<>();
        result.put("ticketNo", ticket.getTicketNo());
        result.put("status", ticket.getStatus());
        return result;
    }

    /** 必填校验：缺字段抛业务异常，前端拿到明确中文提示 */
    private void validate(FeedbackForm form) {
        if (form == null || !StringUtils.hasText(form.getTitle())
                || !StringUtils.hasText(form.getContent())
                || !StringUtils.hasText(form.getPlatform())
                || !StringUtils.hasText(form.getAppVersion())
                || !StringUtils.hasText(form.getPlayerCategoryCode())) {
            throw new BusinessException("请填写完整反馈信息（标题/描述/平台/版本/分类）");
        }
    }

    /** Redis INCR 生成当日工单号：TyyyyMMdd + 4 位自增 */
    private String nextTicketNo() {
        String key = "ticket:seq:" + LocalDate.now().format(DATE_FMT);
        Long seq = stringRedisTemplate.opsForValue().increment(key);
        if (seq == null) {
            seq = 1L;
        }
        // 每次提交给当日 key 续期 2 天；跨天会换新的 key，旧 key 到期自动清除
        stringRedisTemplate.expire(key, 2, TimeUnit.DAYS);
        return String.format("T%s%04d", LocalDate.now().format(DATE_FMT), seq);
    }

    /** 组装分诊请求：工单文本 + 玩家自报 + 全量启用分类 + 版本号 */
    private TriageRequest buildTriageRequest(BugTicket ticket) {
        TriageRequest request = new TriageRequest();
        request.setTicketNo(ticket.getTicketNo());
        request.setTitle(ticket.getTitle());
        request.setContent(ticket.getContent());
        request.setPlatform(ticket.getPlatform());
        request.setAppVersion(ticket.getAppVersion());
        request.setPlayerCategoryCode(ticket.getPlayerCategoryCode());
        request.setTaxonomyVersion(categoryService.currentVersion());

        List<TriageRequest.CategoryCard> cards = new ArrayList<>();
        for (BugCategory c : categoryService.listActive()) {
            TriageRequest.CategoryCard card = new TriageRequest.CategoryCard();
            card.setCode(c.getCode());
            card.setName(c.getName());
            card.setDefinition(c.getDefinition());
            card.setKeywords(c.getKeywords());
            card.setPositiveExamples(c.getPositiveExamples());
            card.setNegativeExamples(c.getNegativeExamples());
            cards.add(card);
        }
        request.setCategories(cards);
        return request;
    }

    /**
     * 把分诊建议写回工单：AI 字段 + 候选/证据 JSON + 优先级 + 分类版本快照。
     *
     * <p><b>关键行为</b>：taxonomyVersion 取分诊请求当时用的版本，存进工单做快照——
     * 以后分类定义改了，也能知道这条工单当初是按哪版定义判的。
     * 只在分诊成功时写入；降级时留 null（表示没跑过真实分诊）。
     *
     * @param ticket 待回写的工单
     * @param ai 分诊结果
     * @param taxonomyVersion 本次分诊使用的分类体系版本
     */
    private void fillAiFields(BugTicket ticket, TriageResponse ai, Integer taxonomyVersion) {
        ticket.setAiCategoryCode(ai.getCategoryCode());
        ticket.setAiCategoryName(ai.getCategoryName());
        ticket.setAiConfidence(ai.getConfidence());
        ticket.setAiReason(ai.getReason());
        ticket.setTaxonomyVersion(taxonomyVersion);
        ticket.setDegraded(Boolean.TRUE.equals(ai.getDegraded()) ? 1 : 0);
        ticket.setReviewPriority(ai.getPriority() == null ? "NORMAL" : ai.getPriority());
        ticket.setCandidatesJson(toJson(ai.getCandidates()));
        ticket.setEvidenceJson(toJson(ai.getEvidence()));
    }

    /** 对象转 JSON 字符串；null 返回 null */
    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException("数据序列化失败：" + e.getMessage());
        }
    }
}
