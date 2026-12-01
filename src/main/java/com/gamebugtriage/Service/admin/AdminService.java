package com.gamebugtriage.Service.admin;

import com.gamebugtriage.pojo.vo.admin.AdminStatsVO;

/**
 * 管理员账号服务契约。
 *
 * <p>架构位置：Java 业务层，实现在 {@code Service.impl.admin.AdminServiceImpl}。
 * 管理员体系只有「登录 / 登出 / 批量吊销」三类操作，没有注册与改密——
 * 账号靠 SQL seed 预置，接口比玩家侧的 {@code UserService} 小得多。
 *
 * <p>与玩家登录共用 {@code JwtUtil} 签发 token，唯一差别是 claims 里的 role=ADMIN，
 * 由 {@code AdminJwtInterceptor} 按角色放行管理端接口。
 *
 * <p><b>存储结构与玩家侧一致</b>：{@code token→token}（拦截器判吊销）
 * + {@code admin_tokens:{id}} Set（登记该管理员所有 token，支持批量吊销）。
 */
public interface AdminService {
    /**
     * 管理员登录，成功返回 JWT。
     *
     * <p><b>参数来源</b>：username / password 来自 {@code /admin/login} 的请求参数。
     *
     * <p><b>关键行为</b>：查 admin 表 → BCrypt 比对 → 签发含 {@code role=ADMIN} 的 JWT →
     * 写 {@code token→token} 并登记进 {@code admin_tokens:{id}} Set。
     *
     * <p><b>异常/边界</b>：账号不存在、密码错误、status=0 都抛 {@code BusinessException}，
     * 由全局异常处理器转成 HTTP 200 + code:1。
     *
     * @param username 管理员账号
     * @param password 明文密码
     * @return JWT token
     */
    String login(String username, String password);

    /**
     * 管理员登出：吊销当前这一个 token。
     *
     * <p><b>参数来源</b>：{@code token} 由 Controller 从 {@code Authorization} 头取，
     * 不接受请求体指定——否则可以伪造别人的 token 把他人踢下线。
     *
     * <p><b>关键行为</b>：删 {@code token→token}（拦截器随后判 key 不存在回 401），
     * 并从 {@code admin_tokens:{id}} 移除该成员，避免 Set 堆积失效 token。
     *
     * <p><b>异常/边界</b>：token 过期/非法/已登出时静默返回，登出必须幂等。
     *
     * @param token 当前请求携带的 JWT
     */
    void logout(String token);

    /**
     * 批量吊销某管理员的全部 token（踢下线所有设备）。
     *
     * <p><b>使用场景</b>：实际项目里只在「管理员手动触发全端下线」时用
     * （如账号被盗、权限回收）；日常登出走 {@link #logout(String)} 只清当前 token。
     *
     * <p><b>关键行为</b>：从 {@code admin_tokens:{id}} 取出全部 token → 批量删
     * {@code token→token} → 删 Set 本身。
     *
     * <p><b>异常/边界</b>：该管理员没有登录过（Set 不存在）时静默返回，不抛异常。
     *
     * @param adminId 管理员主键
     */
    void revokeAllTokens(Long adminId);

    /**
     * 管理台首页四个统计指标（待审量 / 今日提交 / 采纳率 / 平均确认耗时）。
     *
     * <p><b>参数来源</b>：无入参。今日 0 点由实现按 Asia/Shanghai 时区算出。
     *
     * <p><b>关键行为</b>：纯只读查询，一条聚合 SQL 出结果，不写库、不缓存。
     * 演示级数据量小，每次打开管理台直接查库即可；若以后数据量大，
     * 可在此方法上加 Redis 缓存（当前不做）。
     *
     * <p><b>异常/边界</b>：空表时计数返回 0、采纳率返回 0、MTTR 返回 null，不抛异常。
     *
     * @return 统计卡 VO
     */
    AdminStatsVO stats();
}
