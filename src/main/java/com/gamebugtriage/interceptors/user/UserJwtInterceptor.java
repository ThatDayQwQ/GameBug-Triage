package com.gamebugtriage.interceptors.user;

import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.utils.JwtUtil;
import com.gamebugtriage.utils.ThreadLocalUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

/**
 * 玩家 JWT 拦截器 —— 玩家端接口的身份闸门，注册于 {@code WebConfig.addInterceptors}。
 *
 * <p>链路：从 {@code Authorization} 请求头取 token → 查 Redis 是否存在该 token（回答「是否被吊销」）→
 * {@code JwtUtil.parseToken} 验签解出 claims → <b>校验 role 是否等于 {@link #requiredRole()}</b> →
 * 塞进 {@link ThreadLocalUtil} 供 Controller 取用。注册在 {@code /user/**} 上，
 * 登录/注册由 WebConfig 放行。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>token 明文入 Redis</b>：key 和 value 都是 token 本身，TTL 14 天，无登出/吊销接口；
 *       这里只判 key 存在、<b>不比对 value</b>——两者本就相同，比对没有额外意义，
 *       说明 Redis 这层只回答「是否被吊销」，真正身份信息在自包含的 JWT 里。</li>
 *   <li><b>ThreadLocal 存裸 Map</b>：claims 是 {@code Map<String,Object>} 而非强类型 DTO，
 *       取方（如 {@code AgentController.stream}）靠 {@code (Integer) claims.get("id")} 硬转，
 *       键名或类型写错只会在运行时暴露。</li>
 *   <li><b>role 缺失按 USER 兼容</b>：老 token 签发时还没有 role claim，用
 *       {@code getOrDefault("role","USER")} 兜底，避免上线后已登录玩家全被踢出；
 *       管理员拦截器覆写 requiredRole 为 ADMIN，玩家 token 访问管理端会拿到 403。</li>
 *   <li>鉴权失败只回 HTTP 401（角色不符回 403）且不写响应体——前端拿到的是空 body，
 *       不是 {@link Result}。</li>
 * </ul>
 */
@Component
public class UserJwtInterceptor implements HandlerInterceptor {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private JwtUtil jwtUtil; 

    /**
     * 当前拦截器要求的角色；管理员拦截器继承本类后覆写为 ADMIN。
     *
     * <p>做成 protected 方法而非字段，是为了让子类只改一行就能复用整套校验链路。
     *
     * @return "USER"
     */
    protected String requiredRole() {
        return "USER";
    }

    /**
     * 请求前置鉴权：验 token、校验角色，并把 claims 放进请求级上下文。
     *
     * <p><b>关键行为</b>：Redis 判吊销 → JWT 验签 → 比对 role 与 {@link #requiredRole()} →
     * 通过才把 claims 塞进 ThreadLocal。
     *
     * <p><b>异常/边界</b>：token 缺失/过期/篡改/Redis 不通 → 401；角色不符 → 403（先清 ThreadLocal）。
     *
     * @param request  当前请求，token 从 {@code Authorization} 头读取（无 Bearer 前缀）
     * @param response 鉴权失败时只写状态码，不写响应体
     * @param handler  目标处理器，本实现不使用
     * @return {@code true}=放行（claims 已入 ThreadLocal）；{@code false}=已回 401/403 并拦截
     * @throws Exception 方法声明抛出，实际内部全部 catch 后转成状态码
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 登录成功后前端把 token 放在 Authorization 头直接传来；
        // 伪造/篡改的 token 会在后面的验签环节抛异常，同样落到 401
        String token = request.getHeader("Authorization");
        try {
            // Redis 里存的是 token→token、TTL 14 天：只判 key 是否存在，
            // 存在 = 未吊销；不存在（改密被批量删除） = 拒绝
            ValueOperations<String, String> operation = stringRedisTemplate.opsForValue();
            String redisToken = operation.get(token);
            // 不比较 redisToken 与 token 是否相等——两者本就相同，
            // 这层只回答「是否被吊销」，身份由自包含的 JWT 负责
            if (redisToken == null) {
                // 主动抛异常走统一 catch，避免两条返回路径
                throw new RuntimeException();
            }
            // 验签 + 解析 claims（{id, username, role}）；过期/篡改/格式非法都会抛异常 → 401
            Map<String, Object> claims = jwtUtil.parseToken(token);
            // 角色校验：老 token 没有 role 就按 USER 兼容；不符则清理 ThreadLocal 后回 403
            String role = String.valueOf(claims.getOrDefault("role", "USER"));
            if (!requiredRole().equals(role)) {
                ThreadLocalUtil.remove();
                response.setStatus(403);
                return false;
            }
            // 存的是裸 Map 而非强类型 DTO；Controller 取用时自行强转（见类级注释）
            ThreadLocalUtil.setThreadLocal(claims);
            return true;
        } catch (Exception e) {
            // 所有失败（token 缺失/过期/篡改/Redis 不通）一刀切 401：
            // 不区分原因、不写响应体，前端只能看到状态码
            response.setStatus(401);
            return false;
        }
    }

    /**
     * 请求收尾清理：无论成功失败都移除 ThreadLocal 中的 claims。
     *
     * <p>关键坑：Tomcat 线程池复用线程，不清理就会让后续请求读到上一个用户的身份；
     * 白名单接口被 {@code excludePathPatterns} 排除、不经过本拦截器，残留的 claims 会变成「幽灵身份」。
     *
     * @param request  当前请求，本实现不使用
     * @param response 当前响应，本实现不使用
     * @param handler  目标处理器，本实现不使用
     * @param ex       处理过程中抛出的异常，本实现忽略——清理动作无条件执行
     * @throws Exception 方法声明抛出，实际无受检异常
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception ex) throws Exception {
        // 必须清理：线程复用 + 白名单请求不经过本拦截器，
        // 残留的 claims 会被后续请求误读为已登录身份
        ThreadLocalUtil.remove();
    }
}
