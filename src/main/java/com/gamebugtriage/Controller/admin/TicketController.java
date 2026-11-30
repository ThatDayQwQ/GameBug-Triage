package com.gamebugtriage.Controller.admin;

import com.gamebugtriage.Service.admin.TicketService;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.dto.admin.ConfirmRequest;
import com.gamebugtriage.pojo.dto.admin.TicketQuery;
import com.gamebugtriage.pojo.entity.common.BugTicket;
import com.gamebugtriage.pojo.vo.admin.TicketDetailVO;
import com.gamebugtriage.pojo.vo.common.PageVO;
import com.gamebugtriage.utils.ThreadLocalUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端工单工作台 · 转发层 Controller。
 *
 * <p>链路：{@code /admin/tickets/**} → 本类三个薄转发方法 → {@link TicketService} → MySQL
 * （确认时可能再跨服务调 Python 回流案例）。由 {@code AdminJwtInterceptor} 拦截，只放行 role=ADMIN。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>adminId 从 ThreadLocal 取</b>：{@code ConfirmRequest} 里刻意没有 adminId 字段，
 *       前端即便在 body 里塞也影响不到——确认人只能是当前登录者，防冒充。</li>
 *   <li><b>claims 里的 id 是 Long</b>：{@code Admin.id} 是 BIGINT，JWT 反序列化回来是 Long；
 *       强转成 Integer 会 {@code ClassCastException}（玩家侧 User.id 是 Integer，两者不同）。</li>
 * </ul>
 */
@RestController("adminTicketController")
@RequestMapping("/admin/tickets")
public class TicketController {

    /** 工单管理服务：列表 / 详情 / 确认 */
    @Autowired
    private TicketService ticketService;

    /**
     * 分页查询工单列表。
     *
     * <p><b>参数来源</b>：query string 绑定到 {@link TicketQuery}，三个筛选条件均可选。
     *
     * <p><b>关键行为</b>：整段转发给 Service，排序与分页都在 Service 层完成。
     *
     * @param query 查询条件（status / priority / keyword / page / size）
     * @return 分页结果
     */
    @GetMapping
    public Result<PageVO<BugTicket>> page(TicketQuery query) {
        return Result.success(ticketService.page(query));
    }

    /**
     * 查询工单详情（原文 + AI 结论 + 候选 + 证据 + 附件）。
     *
     * @param id 工单主键（path 变量）
     * @return 详情 VO
     */
    @GetMapping("/{id}")
    public Result<TicketDetailVO> detail(@PathVariable Long id) {
        return Result.success(ticketService.detail(id));
    }

    /**
     * 确认工单：采纳或纠正 AI 分类。
     *
     * <p><b>参数来源</b>：id 来自 path；adminId 取自 JWT claims（不可伪造）；
     * categoryCode/note 来自请求体。
     *
     * <p><b>关键行为</b>：只补 adminId 后整段转发；业务规则（分类校验、防重复确认、案例回流）
     * 全在 Service 层。
     *
     * @param id 工单主键（path 变量）
     * @param request 确认请求
     * @return 空 {@link Result}
     */
    @PostMapping("/{id}/confirm")
    public Result<Void> confirm(@PathVariable Long id, @RequestBody ConfirmRequest request) {
        Map<String, Object> claims = ThreadLocalUtil.getThreadLocal();
        // Admin.id 是 BIGINT，JWT 反序列化回来是 Long；这里不能强转 Integer
        Long adminId = ((Number) claims.get("id")).longValue();
        ticketService.confirm(id, adminId, request);
        return Result.success();
    }
}
