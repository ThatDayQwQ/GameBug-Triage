package com.gamebugtriage.Service.user;

import com.gamebugtriage.pojo.dto.user.FeedbackForm;

import java.util.Map;

/**
 * 玩家反馈服务契约 —— 玩家提单的唯一入口。
 *
 * <p>架构位置：Java 业务层，实现在 {@code Service.impl.user.FeedbackServiceImpl}。
 * 负责多附件落盘、工单落库、同步分诊与失败降级，是 P2 最复杂的写链路。
 */
public interface FeedbackService {
    /**
     * 提交一条反馈：保存附件 → 落 PENDING → 同步分诊 → 回写 PENDING_REVIEW。
     *
     * <p><b>关键行为</b>：分诊失败也放行，工单进人工队列（degraded=1、HIGH 优先级），不丢单。
     *
     * @param userId 玩家 id，从 JWT claims 取，不接受前端指定
     * @param form 反馈表单（字段 + 附件）
     * @return {ticketNo, status}
     */
    Map<String, Object> submit(Integer userId, FeedbackForm form);
}
