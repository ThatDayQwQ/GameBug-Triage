package com.gamebugtriage.interceptors.admin;

import com.gamebugtriage.interceptors.user.UserJwtInterceptor;
import org.springframework.stereotype.Component;

/**
 * 管理员 JWT 拦截器 —— 复制玩家拦截器的校验逻辑，只把角色要求改为 ADMIN。
 *
 * <p>链路：继承 {@link UserJwtInterceptor} 的 {@code preHandle}（Redis 判吊销 → JWT 验签 →
 * 注入 ThreadLocal），仅覆写 {@link #requiredRole()} 把角色断言从 USER 改成 ADMIN。
 * 由 {@code WebConfig} 注册到 {@code /admin/**}、{@code /document/**}、{@code /chat/**}。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>继承导致类型歧义</b>：本类是 UserJwtInterceptor 的子类，按父类型注入时会有两个候选 Bean，
 *       所以 WebConfig 里给玩家拦截器加了 {@code @Qualifier("userJwtInterceptor")}；
 *       按本类类型注入只有一个候选，不需要 Qualifier；</li>
 *   <li><b>只认 role=ADMIN</b>：玩家 token 角色是 USER，访问管理端会被这里返回 403，
 *       这是 C 端 / B 端隔离的关键闸门。</li>
 * </ul>
 */
@Component
public class AdminJwtInterceptor extends UserJwtInterceptor {

    /**
     * 覆写角色要求：本拦截器只放行 ADMIN。
     *
     * <p>父类 {@code preHandle} 取 {@code claims.getOrDefault("role","USER")} 与本方法返回值比较，
     * 不匹配则清理 ThreadLocal 并回 403。
     *
     * @return "ADMIN"
     */
    @Override
    protected String requiredRole() {
        return "ADMIN";
    }
}
