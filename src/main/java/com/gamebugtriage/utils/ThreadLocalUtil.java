package com.gamebugtriage.utils;

/**
 * 请求级上下文工具 —— 用 {@code ThreadLocal} 在一次请求内传递当前登录用户的 JWT claims。
 *
 * <p>等价于黑马点评（hmdp）里的 {@code UserHolder}：拦截器 {@code UserJwtInterceptor.preHandle}
 * 验签后把 claims 塞进来，Controller / Service 随处可取，免得每层方法都透传 token 参数。
 * 典型取法：{@code AgentController.stream} 里 {@code (Integer) claims.get("id")} 得到 userId，
 * 该 id 来自 JWT、前端伪造不了（与前端直传的 {@code collectionName} 形成对照）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>存的是裸 Map，不是强类型 DTO</b>：这里用原始类型 {@code ThreadLocal}（无泛型），
 *       {@code getThreadLocal()} 靠 unchecked 强转返回，键名与类型全靠约定，写错只在运行时炸。</li>
 *   <li><b>必须清理</b>：Tomcat 线程池复用线程，{@code UserJwtInterceptor.afterCompletion} 无条件调
 *       {@link #remove()}；漏掉就会把上一个用户的身份泄漏给后续请求。</li>
 * </ul>
 */
public class ThreadLocalUtil {
    /** 请求级存储：原始类型 ThreadLocal（未用泛型），实际放的是 {@code JwtUtil.parseToken} 返回的 {@code Map<String,Object>} */
    private static final ThreadLocal THREAD_LOCAL = new ThreadLocal();

    /**
     * 取出当前请求绑定的身份上下文。
     *
     * @param <T> 调用方期望的类型，实际靠 unchecked 强转（通常是 {@code Map<String,Object>}）
     * @return 当前线程绑定的 claims；未登录 / 未设置时为 null
     */
    public static <T> T getThreadLocal() {
        // 裸强转：调用方写错泛型不会发生在这里，而是等到 get("id") 强转时才 ClassCastException
        return (T) THREAD_LOCAL.get();
    }
    /**
     * 写入当前请求的身份上下文。
     *
     * @param value JWT claims（裸 Map），由 {@code UserJwtInterceptor} 验签成功后写入
     */
    public static void setThreadLocal(Object value){
        THREAD_LOCAL.set(value);
    }

    /**
     * 清理当前线程的身份上下文，防止线程复用导致身份串味。
     */
    public static void remove(){
        // 不 remove 只 set(null) 也不彻底：ThreadLocalMap 里的条目会残留
        THREAD_LOCAL.remove();
    }
}
