package com.gamebugtriage.utils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.Map;

/**
 * JWT 签发与验签工具 —— 用户体系里「身份自包含」的载体。
 *
 * <p>token 用 {@code HMAC256(jwt.secret)} 签名，payload 只有一个 claim {@code claims}，
 * 内容就是登录时塞进去的 {@code {id, username}}；有效期固定 14 天。
 * 登录成功后 token 以 {@code token→token} 明文写 Redis（同 TTL），另存进
 * {@code user_tokens:{id}} Set 供改密时批量吊销。
 *
 * <p><b>关键坑：JWT 存 Redis 的意义</b>：token 本身已自包含身份、验签即可信，
 * Redis 那一层不是用来「查身份」，而是回答「是否被吊销」——无状态 JWT 天生无法主动失效，
 * 这里用 Redis 补了一个可撤销开关。但 {@code UserJwtInterceptor} 只判 key 存在、不比对 value，
 * 且没有登出接口，实际只有「改密」这一条吊销路径；14 天内 token 泄露即全程可用。
 * 密钥来自配置，一旦泄漏即意味着任何人可伪造任意用户的 token。
 */
@Component
public class JwtUtil {

    /** HMAC256 签名密钥，来自 {@code ${jwt.secret}}；签发与验签用同一把 KEY，泄漏即可伪造 token */
    @Value("${jwt.secret}")
    private String KEY;


    /**
     * 签发 JWT：把 claims（通常是 {@code id + username}）打包进 {@code claims} claim。
     *
     * @param claims 身份声明，由 {@code UserServiceImpl.judge} 里 new 的 HashMap 装入；{@code id} 来自数据库，前端伪造不了
     * @return 签名后的 token 字符串，登录接口经 {@code Result.data} 返回前端，同时明文入 Redis
     */
    public String genToken(Map<String, Object> claims) {
        return JWT.create()
                // 不把 id/username 摊平到顶层，而是统一塞进一个 claims 对象：
                // 解析时只需取一个 claim（asMap()），结构稳定
                .withClaim("claims", claims)
                // 固定 14 天，与 Redis 里 token 的 TTL 一致；没有刷新令牌机制
                .withExpiresAt(new Date(System.currentTimeMillis() + 14L*24*60*60*1000))
                // HMAC256 对称签名：签发和验签用同一把 KEY
                .sign(Algorithm.HMAC256(KEY));
    }

    /**
     * 验签并解析 claims：签名不匹配或已过期都会抛异常，由调用方转成 401。
     *
     * @param token 前端 {@code Authorization} 头里的 token
     * @return {@code Map<String,Object>}，含 {@code id}（Integer）与 {@code username}（String）；
     *         调用方按裸 Map 使用，无强类型校验（见 {@link ThreadLocalUtil}）
     * @throws com.auth0.jwt.exceptions.JWTVerificationException 签名不匹配 / token 过期 / 格式非法
     */
    public Map<String, Object> parseToken(String token) {
        return JWT.require(Algorithm.HMAC256(KEY))
                .build()
                // 验签就在这一步完成：失败直接抛异常，本方法不兜底
                .verify(token)
                // 只取一个 claims 对象，与 genToken 的写入结构对应
                .getClaim("claims")
                .asMap();
    }
}
