package com.gamebugtriage.Service.admin;

import com.gamebugtriage.pojo.dto.admin.ConfirmRequest;
import com.gamebugtriage.pojo.dto.admin.TicketQuery;
import com.gamebugtriage.pojo.entity.common.BugTicket;
import com.gamebugtriage.pojo.vo.admin.TicketDetailVO;
import com.gamebugtriage.pojo.vo.common.PageVO;

/**
 * 工单管理服务契约 —— 管理端工作台的全部读写能力。
 *
 * <p>架构位置：Java 业务层，实现在 {@code Service.impl.admin.TicketServiceImpl}。
 * 三个方法对应管理端三个接口：列表（分页）、详情（JSON 解析）、确认（状态机 + 案例回流）。
 *
 * <p>与玩家侧 {@code FeedbackService} 的关系：玩家提单写，管理端确认读+改，
 * 两端共用 {@code bug_ticket} 表，但职责完全分开。
 */
public interface TicketService {

    /**
     * 分页查询工单列表，支持状态 / 优先级 / 关键词筛选。
     *
     * <p><b>关键行为</b>：分页用 MyBatis-Plus 插件下推 {@code LIMIT}；
     * 排序在 SQL 里按优先级做（{@code HIGH→NORMAL→LOW}），同优先级按创建时间倒序。
     *
     * @param query 查询条件（三个筛选 + 分页参数）
     * @return 分页结果，只含 records/total/current/size/pages
     */
    PageVO<BugTicket> page(TicketQuery query);

    /**
     * 查询工单详情，把三个 JSON 字符串字段解析成数组。
     *
     * @param id 工单主键
     * @return 详情 VO（工单实体 + 附件 + 候选 + 证据）
     */
    TicketDetailVO detail(Long id);

    /**
     * 确认工单：写最终分类 + 确认人 + 确认时间，纠正时回流案例。
     *
     * <p><b>关键行为</b>：
     * <ol>
     *   <li>校验分类存在且启用，防止把停用 code 写进工单；</li>
     *   <li>条件更新（{@code status <> CONFIRMED}）防并发重复确认；</li>
     *   <li>仅当「最终分类 ≠ AI 建议分类」时调 Python 回流案例，失败只记日志不回滚。</li>
     * </ol>
     *
     * @param id 工单主键
     * @param adminId 当前管理员 id，从 JWT claims 取，不接受前端指定
     * @param request 确认请求（categoryCode 必填、note 选填）
     */
    void confirm(Long id, Long adminId, ConfirmRequest request);
}
