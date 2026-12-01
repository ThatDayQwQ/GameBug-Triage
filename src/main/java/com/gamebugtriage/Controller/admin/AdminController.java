package com.gamebugtriage.Controller.admin;

import com.gamebugtriage.Service.admin.AdminService;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.vo.admin.AdminStatsVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端登录入口 · Java 业务层（非纯转发）。
 *
 * <p>链路：{@code POST /admin/login} → {@link #login} → {@link AdminService#login}
 * → 查 admin 表 + BCrypt 比对 + 签发 role=ADMIN 的 JWT。
 * 本接口在 {@code WebConfig} 里放行（不带 token 也能调），因为登录本身就是要拿 token。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>用户名/密码走 @RequestParam 而非 @RequestBody</b>：与现有 {@code /user/login} 保持一致，
 *       前端按 query/form 参数传；</li>
 *   <li><b>鉴权失败由 Service 抛 BusinessException</b>，全局处理器吞成 HTTP 200 + code:1，
 *       前端必须解析 code 判断成败，不能只看 HTTP 状态码。</li>
 * </ul>
 */
@RestController
@RequestMapping("/admin")
public class AdminController {

    /** 管理员登录服务：查库 + BCrypt + JWT 签发 */
    @Autowired
    private AdminService adminService;

    /**
     * 管理员登录，成功时 data 为 JWT token。
     *
     * <p><b>参数来源</b>：username / password 由前端以请求参数传入。
     *
     * <p><b>关键行为</b>：整段转发给 {@link AdminService#login}，Controller 不含业务逻辑。
     *
     * <p><b>异常/边界</b>：账号不存在 / 密码错 / 已禁用统一返回 {@code Result.error("用户名或密码错误")}。
     *
     * @param username 管理员账号
     * @param password 明文密码
     * @return 包装在 {@link Result} 中的 JWT token
     */
    @PostMapping("/login")
    public Result<String> login(@RequestParam String username, @RequestParam String password) {
        return Result.success(adminService.login(username, password));
    }

    /**
     * 管理员登出：吊销当前 token。
     *
     * <p><b>参数来源</b>：token 从 {@code Authorization} 请求头取，不接受请求体指定。
     *
     * <p><b>关键行为</b>：删 Redis 里 {@code token→token} 的吊销记录，拦截器随后判 key
     * 不存在即回 401；同时从 {@code admin_tokens:{id}} 移除该成员。
     *
     * <p><b>异常/边界</b>：本接口<b>不</b>加入拦截器白名单（WebConfig 只放行 {@code /admin/login}），
     * 必须先通过拦截器拿到合法 token 才能吊销它。token 过期/已登出时 Service 静默返回，
     * 登出是幂等操作。
     *
     * @param token Authorization 请求头中的 JWT
     * @return 空 {@link Result}
     */
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader("Authorization") String token) {
        adminService.logout(token);
        return Result.success();
    }

    /**
     * 管理台首页统计卡：待审量 / 今日提交 / 建议采纳率 / 平均确认耗时。
     *
     * <p><b>参数来源</b>：无入参；今日 0 点由 Service 按 Asia/Shanghai 算出。
     *
     * <p><b>关键行为</b>：纯只读查询，一条聚合 SQL 出结果。当前不走缓存——
     * 演示数据量小，每次查库即可；数据量大时可在 Service 层加 Redis 缓存。
     *
     * <p><b>异常/边界</b>：空表返回全 0（MTTR 为 null），不抛异常。
     * 由 {@code AdminJwtInterceptor} 拦截，只放行 role=ADMIN。
     *
     * @return 包装在 {@link Result} 中的 {@link com.gamebugtriage.pojo.vo.admin.AdminStatsVO}
     */
    @GetMapping("/stats")
    public Result<AdminStatsVO> stats() {
        return Result.success(adminService.stats());
    }
}
