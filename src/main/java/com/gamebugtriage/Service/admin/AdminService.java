package com.gamebugtriage.Service.admin;

/**
 * 管理员登录服务契约。
 *
 * <p>架构位置：Java 业务层，实现在 {@code Service.impl.admin.AdminServiceImpl}。
 * 只暴露一个 login 方法——管理员体系当前只有登录，没有注册/改密/登出，
 * 账号靠 SQL seed 预置，故接口比玩家侧的 {@code UserService} 小得多。
 *
 * <p>与玩家登录共用 {@code JwtUtil} 签发 token，唯一差别是 claims 里的 role=ADMIN，
 * 后续由 {@code AdminJwtInterceptor} 按角色放行管理端接口。
 */
public interface AdminService {
    /**
     * 管理员登录，成功返回 JWT。
     *
     * <p><b>参数来源</b>：username / password 来自 {@code /admin/login} 的请求参数。
     *
     * <p><b>关键行为</b>：查 admin 表 → BCrypt 比对 → 签发含 {@code role=ADMIN} 的 JWT → token 明文写 Redis。
     *
     * <p><b>异常/边界</b>：账号不存在、密码错误、status=0 都抛 {@code BusinessException}，
     * 由全局异常处理器转成 HTTP 200 + code:1。
     *
     * @param username 管理员账号
     * @param password 明文密码
     * @return JWT token
     */
    String login(String username, String password);
}
