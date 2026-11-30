package com.gamebugtriage.Service.impl.admin;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gamebugtriage.Service.admin.AdminService;
import com.gamebugtriage.mapper.admin.AdminMapper;
import com.gamebugtriage.pojo.entity.admin.Admin;
import com.gamebugtriage.utils.BusinessException;
import com.gamebugtriage.utils.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 管理员登录实现 —— 抄 {@code UserServiceImpl.judge} 的骨架，只把角色换成 ADMIN。
 *
 * <p>链路：{@code /admin/login} → {@link #login} → {@code lambdaQuery} 查 admin 表 →
 * BCrypt 比对 → {@link JwtUtil#genToken} 签发带 {@code role=ADMIN} 的 claims →
 * token→token 明文写 Redis（14 天），供拦截器判断「是否被吊销」。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>和玩家登录共用 JwtUtil</b>：JWT 结构一样，靠 claims 里的 role 区分身份；
 *       所以 {@code AdminJwtInterceptor} 必须校验 role，否则玩家 token 也能进管理端。</li>
 *   <li><b>管理员没有 user_tokens:{id} Set</b>：没有改密/登出功能，不需要批量吊销，
 *       只存 token→token 即可（比玩家侧简单）。</li>
 *   <li><b>status=0 显式拦截</b>：数据库存了禁用账号也能被查出来，必须在 Service 层挡住。</li>
 * </ul>
 */
@Service
public class AdminServiceImpl extends ServiceImpl<AdminMapper, Admin> implements AdminService {

    /** BCrypt 单向哈希：注册/改密时加密，登录时用 matches(明文, 哈希) 比对 */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** JWT 工具：用 claims 签发自包含 token（{id, username, role}） */
    @Autowired
    private JwtUtil jwtUtil;

    /** Redis 操作：登录态 token→token 明文，供拦截器判断是否被吊销 */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 管理员登录：查库 + BCrypt 校验 + 签发 JWT + 写 Redis。
     *
     * <p><b>参数来源</b>：Controller 转发来的 username / password，均来自请求参数。
     *
     * <p><b>关键行为</b>：claims 放 id/username/role 三个非 null 值，用 HashMap 而非 Map.of
     * （Map.of 遇 null 直接 NPE，是老代码踩过的坑）；token 以 key=value 明文存 14 天。
     *
     * <p><b>异常/边界</b>：账号不存在 / 已禁用 / 密码错误统一抛 {@code BusinessException("用户名或密码错误")}，
     * 不区分原因，避免枚举账号。
     *
     * @param username 管理员账号
     * @param password 明文密码
     * @return JWT token
     */
    @Override
    public String login(String username, String password) {
        // 按用户名查一条；username 有唯一索引，one() 不会返回多条
        Admin admin = lambdaQuery()
                .eq(Admin::getUsername, username)
                .one();
        // 三重校验合并成一个错误：不暴露"账号存在但被禁用/密码错"这类信息
        if (admin == null
                || !Integer.valueOf(1).equals(admin.getStatus())
                || !passwordEncoder.matches(password, admin.getPassword())) {
            throw new BusinessException("用户名或密码错误");
        }

        // claims 用 HashMap 而非 Map.of：三个值都非 null，且自包含身份与角色
        Map<String, Object> claims = new HashMap<>();
        claims.put("id", admin.getId());
        claims.put("username", admin.getUsername());
        claims.put("role", "ADMIN");

        String token = jwtUtil.genToken(claims);
        // 管理员没有改密/登出功能，只存 token→token 供拦截器判断是否被吊销
        stringRedisTemplate.opsForValue().set(token, token, 14, TimeUnit.DAYS);
        return token;
    }
}
