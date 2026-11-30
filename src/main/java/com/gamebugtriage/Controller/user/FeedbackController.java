package com.gamebugtriage.Controller.user;

import com.gamebugtriage.Service.user.FeedbackService;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.dto.user.FeedbackForm;
import com.gamebugtriage.utils.ThreadLocalUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 玩家反馈提单入口 · 转发层 Controller。
 *
 * <p>链路：{@code POST /user/feedback}（multipart）→ {@link #submit}（从 JWT 补 userId）
 * → {@link FeedbackService#submit} → 附件落盘 + 工单落库 + 同步分诊。
 * 由 {@code UserJwtInterceptor} 拦截，只放行 role=USER。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>用 {@code @ModelAttribute} 而非 {@code @RequestBody}</b>：multipart 表单不能按 JSON 解析，
 *       文本字段与文件数组由 Spring 按名字绑定到 {@link FeedbackForm}；</li>
 *   <li><b>userId 从 ThreadLocal 取</b>：前端即便在表单里塞 userId 也影响不到，防冒充他人提单。</li>
 * </ul>
 */
@RestController
@RequestMapping("/user/feedback")
public class FeedbackController {

    /** 玩家反馈服务：落库 + 分诊编排 */
    @Autowired
    private FeedbackService feedbackService;

    /**
     * 提交反馈（multipart：文本字段 + 附件文件）。
     *
     * <p><b>参数来源</b>：form 来自 multipart 表单；userId 取自 JWT claims（不可伪造）。
     *
     * <p><b>关键行为</b>：只补 userId 后整段转发给 Service，Controller 不含业务逻辑。
     *
     * <p><b>异常/边界</b>：必填缺失 / 附件非法 / 写库失败由 Service 抛 BusinessException，
     * 全局处理器转成 HTTP 200 + code:1。
     *
     * @param form 反馈表单
     * @return 包装在 {@link Result} 中的 {ticketNo, status}
     */
    @PostMapping
    public Result<Map<String, Object>> submit(@ModelAttribute FeedbackForm form) {
        Map<String, Object> claims = ThreadLocalUtil.getThreadLocal();
        Integer userId = (Integer) claims.get("id");
        return Result.success(feedbackService.submit(userId, form));
    }
}
