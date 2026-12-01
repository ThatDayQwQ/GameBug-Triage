package com.gamebugtriage.Service.impl.admin;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gamebugtriage.Service.admin.AdminService;
import com.gamebugtriage.mapper.admin.AdminMapper;
import com.gamebugtriage.mapper.common.BugTicketMapper;
import com.gamebugtriage.pojo.entity.admin.Admin;
import com.gamebugtriage.pojo.vo.admin.AdminStatsVO;
import com.gamebugtriage.utils.BusinessException;
import com.gamebugtriage.utils.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 管理员账号实现 —— 与玩家侧 {@code UserServiceImpl} 采用同一套 token 存储结构。
 *
 * <p>链路：{@code /admin/login} → {@link #login} → 查 admin 表 → BCrypt 比对 →
 * 签发带 {@code role=ADMIN} 的 JWT → 写 {@code token→token} + 登记 {@code admin_tokens:{id}} Set。
 * 登出走 {@link #logout} 清当前 token，{@link #revokeAllTokens} 用于全端下线。
 *
 * <p><b>为什么和玩家侧用同一套结构</b>：
 * <ul>
 *   <li>管理员也需要登出（原型每个管理页右上角都有「退出」按钮）；</li>
 *   <li>账号被盗 / 离职 / 权限回收时需要能立刻踢下线，而不是干等 14 天过期；</li>
 *   <li>两份实现逻辑对称，好维护也好讲——差异只在「用哪张表校验密码」。</li>
 * </ul>
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>和玩家登录共用 JwtUtil</b>：JWT 结构一样，靠 claims 里的 role 区分身份；
 *       所以 {@code AdminJwtInterceptor} 必须校验 role，否则玩家 token 也能进管理端。</li>
 *   <li><b>Set 的 TTL 只在首次创建时设</b>：若无条件 expire，只要管理员 14 天内登录过一次，
 *       Set 就永不过期，里面的过期 token 会一直堆积。</li>
 *   <li><b>status=0 显式拦截</b>：数据库里存了禁用账号也能被查出来，必须在 Service 层挡住。</li>
 * </ul>
 */
@Slf4j
@Service
public class AdminServiceImpl extends ServiceImpl<AdminMapper, Admin> implements AdminService {

    /** 管理员 token 集合的 Redis key 前缀：admin_tokens:{adminId} */
    private static final String ADMIN_TOKENS_PREFIX = "admin_tokens:";

    /** BCrypt 单向哈希：登录时用 matches(明文, 哈希) 比对 */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** JWT 工具：用 claims 签发自包含 token（{id, username, role}） */
    @Autowired
    private JwtUtil jwtUtil;

    /** Redis 操作：token→token（判吊销）+ admin_tokens:{id} Set（批量吊销） */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /** 工单表 Mapper：管理台统计用它的原生聚合 SQL */
    @Autowired
    private BugTicketMapper bugTicketMapper;

    /** 统计口径常量：与 bug_ticket.status 保持一致 */
    private static final String STATUS_PENDING_REVIEW = "PENDING_REVIEW";
    private static final String STATUS_CONFIRMED = "CONFIRMED";

    /** 统计时区：与 application.yml 的 serverTimezone=Asia/Shanghai 一致 */
    private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");

    /**
     * 管理员登录：查库 + BCrypt 校验 + 签发 JWT + 写 Redis。
     *
     * <p><b>参数来源</b>：Controller 转发来的 username / password，均来自请求参数。
     *
     * <p><b>关键行为</b>：claims 放 id/username/role 三个非 null 值，用 HashMap 而非 Map.of
     * （Map.of 遇 null 直接 NPE）；token 以 key=value 明文存 14 天，并登记进 Set。
     *
     * <p><b>异常/边界</b>：账号不存在 / 已禁用 / 密码错误统一抛
     * {@code BusinessException("用户名或密码错误")}，不区分原因，避免枚举账号。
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
        // ① token→token：拦截器只判 key 是否存在，用来回答"token 是否被吊销"
        stringRedisTemplate.opsForValue().set(token, token, 14, TimeUnit.DAYS);

        // ② admin_tokens:{id} Set：登记该管理员所有 token，供登出精确清理 / 批量踢下线
        String tokensKey = ADMIN_TOKENS_PREFIX + admin.getId();
        stringRedisTemplate.opsForSet().add(tokensKey, token);
        // 只在 Set 还没有过期时间时设置（TTL=-1 表示永不过期），避免每次登录续命
        Long ttl = stringRedisTemplate.getExpire(tokensKey, TimeUnit.SECONDS);
        if (ttl == null || ttl < 0) {
            stringRedisTemplate.expire(tokensKey, 14, TimeUnit.DAYS);
        }

        log.info("管理员登录成功 - username:{}", admin.getUsername());
        return token;
    }

    /**
     * 管理员登出：吊销当前 token，并从 admin_tokens:{id} 移除该成员。
     *
     * <p><b>参数来源</b>：token 由 Controller 从 Authorization 头取。
     *
     * <p><b>关键行为</b>：先删 {@code token→token}（即使后续解析失败也已失效），
     * 再解析出 adminId 做 {@code SREM}——用 SREM 而非整删 Set，避免把该管理员
     * 在别的设备上的 token 一起踢掉。
     *
     * <p><b>异常/边界</b>：token 过期/非法时静默返回，登出必须幂等。
     *
     * @param token 当前请求携带的 JWT
     */
    @Override
    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        // 先删吊销记录：这一步成功，token 就已经失效了
        stringRedisTemplate.delete(token);
        try {
            Map<String, Object> claims = jwtUtil.parseToken(token);
            // Admin.id 是 BIGINT，JWT 反序列化回来是 Long/Integer，统一按 Number 处理
            Number adminId = (Number) claims.get("id");
            if (adminId != null) {
                stringRedisTemplate.opsForSet().remove(ADMIN_TOKENS_PREFIX + adminId.longValue(), token);
            }
            log.info("管理员登出成功 - adminId:{}", adminId);
        } catch (Exception e) {
            // token 已过期或格式非法：token→token 已删，登出目的已达成
            log.warn("管理员登出时解析 token 失败（已忽略）: {}", e.getMessage());
        }
    }

    /**
     * 批量吊销某管理员的全部 token（全端下线）。
     *
     * <p><b>使用场景</b>：只在管理员手动触发全端下线时用（账号被盗、权限回收）；
     * 日常登出走 {@link #logout(String)}，只清当前 token。
     *
     * <p><b>关键行为</b>：从 Set 取出全部 token → 批量删 {@code token→token} → 删 Set 本身。
     *
     * <p><b>异常/边界</b>：该管理员没登录过（Set 不存在）时静默返回。
     *
     * @param adminId 管理员主键
     */
    @Override
    public void revokeAllTokens(Long adminId) {
        String tokensKey = ADMIN_TOKENS_PREFIX + adminId;
        Set<String> tokens = stringRedisTemplate.opsForSet().members(tokensKey);
        if (tokens != null && !tokens.isEmpty()) {
            // 批量删吊销记录，使这些 token 在拦截器处立即失效
            stringRedisTemplate.delete(tokens);
        }
        // 再删 Set 本身，避免残留空集合
        stringRedisTemplate.delete(tokensKey);
        log.info("管理员全端下线 - adminId:{}, 吊销 token 数:{}", adminId, tokens == null ? 0 : tokens.size());
    }

    /**
     * 管理台首页四个统计指标。
     *
     * <p><b>关键行为</b>：按 Asia/Shanghai 算出今日 0 点，交给
     * {@link BugTicketMapper#selectStats} 一条 SQL 聚合出四个指标。
     *
     * <p><b>为什么用 Asia/Shanghai</b>：{@code application.yml} 的 JDBC URL 带
     * {@code serverTimezone=Asia/Shanghai}，若这里用系统默认时区，部署机在 UTC 时
     * 「今日」会差 8 小时。
     *
     * <p><b>异常/边界</b>：空表时 SQL 已用 COALESCE 兜底计数为 0、采纳率为 0；
     * MTTR 无样本时为 null，前端按「暂无数据」展示。
     *
     * @return 统计卡 VO
     */
    @Override
    public AdminStatsVO stats() {
        LocalDateTime todayStart = LocalDate.now(ZONE_SHANGHAI).atStartOfDay();
        AdminStatsVO vo = bugTicketMapper.selectStats(
                STATUS_PENDING_REVIEW, STATUS_CONFIRMED, todayStart);
        if (vo == null) {
            // 聚合查询理论上必返回一行（即使全为 0），这里只是防御性兜底
            vo = new AdminStatsVO();
            vo.setPendingCount(0L);
            vo.setTodayCount(0L);
            vo.setAdoptRate(0.0);
        }
        log.info("管理台统计 - pending={}, today={}, adoptRate={}%, mttr={}s",
                vo.getPendingCount(), vo.getTodayCount(), vo.getAdoptRate(), vo.getAvgConfirmSeconds());
        return vo;
    }
}
