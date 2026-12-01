package com.gamebugtriage.pojo.dto.admin;

import lombok.Data;

/**
 * 工单列表查询参数 —— {@code GET /admin/tickets} 的 query string 绑定对象。
 *
 * <p>三个筛选条件都是可选的：不传则该维度不过滤。分页参数有默认值，
 * 前端不传也能正常工作。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>size 有上限</b>：MyBatis-Plus 分页插件配了 maxLimit=500，超过会被压回 500，
 *       这里不再重复校验。</li>
 *   <li><b>keyword 匹配三列</b>：{@code ticket_no / title / content}，用 OR 连接。
 *       {@code content} 是 TEXT，数据量大时 {@code LIKE '%x%'} 会慢，但演示级数据量无所谓。</li>
 * </ul>
 */
@Data
public class TicketQuery {
    /** 工单状态：PENDING / PENDING_REVIEW / CONFIRMED；为空则不过滤 */
    private String status;

    /** 审核优先级：HIGH / NORMAL / LOW；为空则不过滤 */
    private String priority;

    /** 关键词，模糊匹配 ticket_no / title / content；为空则不过滤 */
    private String keyword;

    /**
     * 「待纠正」筛选：只返回 AI 建议与玩家自报不一致的工单。
     * 对应原型 admin.html 的「待纠正」按钮（playerCategory !== aiCategory）。
     */
    private Boolean mismatch;

    /**
     * 「采纳 AI」筛选：只返回最终分类 = AI 建议的已确认工单。
     * 对应原型 confirmed.html 的「采纳 AI」按钮（final === ai）。
     */
    private Boolean adopted;

    /**
     * 「人工纠正」筛选：只返回最终分类 != AI 建议的已确认工单。
     * 对应原型 confirmed.html 的「人工纠正」按钮（final !== ai）。
     */
    private Boolean corrected;

    /** 页码，从 1 开始，默认第 1 页 */
    private Integer page = 1;

    /** 每页条数，默认 10；上限由分页插件的 maxLimit=500 兜底 */
    private Integer size = 10;
}
