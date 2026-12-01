package com.gamebugtriage.pojo.vo.admin;

import lombok.Data;

/**
 * 管理台统计卡 VO —— {@code GET /admin/stats} 的返回体，对应原型 4 个 stat-card。
 *
 * <p>字段由 {@code BugTicketMapper.selectStats} 的一条聚合 SQL 直接映射，
 * 字段名与 SQL 里的别名一致（pendingCount / todayCount / adoptRate / avgConfirmSeconds），
 * MyBatis-Plus 会自动做下划线转驼峰与别名匹配。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>空表时 SUM 返回 NULL</b>：计数类字段 SQL 里已用 {@code COALESCE} 兜底为 0，
 *       avgConfirmSeconds 无样本时为 null，前端需按「暂无数据」展示；
 *   <li><b>adoptRate 是百分比数值不是小数</b>：SQL 里已乘 100，返回 72.0 表示 72%，
 *       前端直接拼 "%" 即可，不要重复乘 100。</li>
 * </ul>
 */
@Data
public class AdminStatsVO {
    /** 待审工单数（status=PENDING_REVIEW） */
    private Long pendingCount;

    /** 今日提交数（create_time >= 今日 0 点，Asia/Shanghai） */
    private Long todayCount;

    /** 建议采纳率，百分比数值：72.0 表示 72%。空表/无已确认工单时为 0 */
    private Double adoptRate;

    /** 平均确认耗时（秒），AVG(confirmed_at - create_time)。无已确认工单时为 null */
    private Long avgConfirmSeconds;
}
