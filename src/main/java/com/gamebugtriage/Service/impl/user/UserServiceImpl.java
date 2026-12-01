package com.gamebugtriage.Service.impl.user;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gamebugtriage.Service.user.UserService;
import com.gamebugtriage.mapper.user.UserMapper;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.entity.user.User;

import com.gamebugtriage.utils.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import com.gamebugtriage.utils.ThreadLocalUtil;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 用户体系业务实现 · Java 业务层（非纯转发）。
 *
 * <p>职责：注册（BCrypt 加密）、登录（比对 + JWT 签发 + token 入 Redis）、资料与头像更新、
 * 修改密码与批量吊销。身份相关操作的用户 id 一律从 {@link ThreadLocalUtil} 的 JWT claims 取，
 * <b>不接受前端指定</b>。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>token 明文入 Redis</b>：登录时把 token 同时作为 key 和 value 明文写入，14 天过期，
 *       无登出/吊销接口；UserJwtInterceptor 只判 key 存在、不比对 value。</li>
 *   <li><b>JWT 存 Redis 的意义</b>：token 自包含 {@code {id, username}}，Redis 的
 *       {@code token→token} 只回答"是否被吊销"，并靠 {@code user_tokens:{id}} Set 支持改密时
 *       批量吊销（一次删除该用户所有 token）。</li>
 *   <li><b>Mapper 空接口 ≠ 无 DB 交互</b>：{@code UserMapper} 空接口继承 {@code BaseMapper}，
 *       SQL 由 MyBatis-Plus 运行时生成；{@code LambdaQueryWrapper} 是类型安全的条件构造器。</li>
 *   <li><b>ThreadLocal 存裸 Map</b>：{@code ThreadLocalUtil} 里放的是 JWT claims（Map），
 *       不是强类型 DTO；拦截器在 afterCompletion 必须清理，否则线程复用会串用户。</li>
 * </ul>
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    /** 空接口继承 BaseMapper，通用 CRUD 的 SQL 由 MyBatis-Plus 运行时生成 */
    @Autowired
    private UserMapper userMapper;
    /** BCrypt 单向哈希：注册加密、登录比对，明密码永不落库 */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** Redis 操作：存 token→token 明文（判吊销）与 user_tokens:{id} Set（批量吊销） */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /** JWT 工具：用 claims 签发自包含 token（{id, username}） */
    @Autowired
    private JwtUtil jwtUtil;

    /**
     * 注册用户：BCrypt 加密后写库。
     *
     * @param username 用户名（Controller 已查重）
     * @param password 明文密码
     */
    @Override
    public void register(String username, String password) {
        //加密
        log.info("用户注册 - username:{}", username);
        String encodedPassword = passwordEncoder.encode(password);
        //添加
        User user = new User();
        user.setUsername(username);
        // 存的是哈希，不是明文；登录比对用 matches(明文, 哈希)
        user.setPassword(encodedPassword);
        userMapper.insert(user);
        log.info("用户注册成功 - username:{}", username);
    }

    /**
     * 按用户名查询用户，显式 select 需要的列（含密码哈希，供登录比对）。
     *
     * <p><b>关键行为</b>：select 列在 P1 去掉了 email（字段已从实体与 user 表删除），
     * 现在只取 id / username / password / userPic / nickname。
     *
     * @param username 用户名
     * @return 用户记录；不存在返回 null
     */
    @Override
    public User findByUsername(String username) {
        log.info("查询用户 - username:{}", username);
        // 类型安全的条件构造器：eq 拼 WHERE username=?，select 限定返回列
        LambdaQueryWrapper<User> wrapper = Wrappers.lambdaQuery();
        wrapper.select(User::getId, User::getUsername, User::getPassword, User::getUserPic, User::getNickname)
                .eq(User::getUsername, username);
        User user = userMapper.selectOne(wrapper);
        log.info("查询用户成功 - username:{},found:{}", username, user != null);
        return user;
    }

    /**
     * 判定登录：BCrypt 比对密码，成功则签发 JWT 并写 Redis。
     *
     * <p><b>关键行为</b>：claims 放 {@code id/username/role=USER}（自包含，P1 起带 role 供拦截器区分角色）；
     * token 明文存为 {@code token→token}（14 天），并加入 {@code user_tokens:{id}} Set 以支持改密批量吊销。
     *
     * <p><b>异常/边界</b>：密码错误返回 {@code Result.error("密码错误")}；
     * 用户不存在由 Controller 层先查再决定，不走本方法。
     *
     * @param u 已查出的用户（含密码哈希）
     * @param password 明文密码
     * @return 成功时 data 为 JWT；密码错误返回 {@code Result.error}
     */
    @Override
    public Result judge(User u, String password) {
        log.info("用户登录 - username:{}", u.getUsername());
        // matches(前端明文, 库里哈希)：成立即密码正确，明文密码全程不落库
        if (passwordEncoder.matches(password, u.getPassword())) {
            // claims 用 HashMap 而非 Map.of：三个非 null 值，自包含身份 + 角色（P1 新增 role）
            Map<String, Object> claims = new HashMap<>();
            claims.put("id", u.getId());
            claims.put("username", u.getUsername());
            claims.put("role", "USER");
            String token = jwtUtil.genToken(claims);
            //保存token到redis
            ValueOperations<String, String> operation = stringRedisTemplate.opsForValue();
            // key=value=token，明文存 14 天：拦截器只判 key 存在，用来回答"token 是否被吊销"
            operation.set(token, token, 14, TimeUnit.DAYS);
            //保存用户的token到redis
            // 以用户 id 建 Set，登记该用户所有 token，供登出/改密时精确清理
            String userTokensKey = "user_tokens:" + u.getId();
            stringRedisTemplate.opsForSet().add(userTokensKey, token);
            // 只在 Set 还没有过期时间时设置 TTL（TTL=-1 表示永不过期）。
            // 若每次登录都无条件 expire，只要用户 14 天内登录过一次，Set 就永远不过期，
            // 里面的过期 token 会一直堆积——这是改造前的真实缺陷。
            Long ttl = stringRedisTemplate.getExpire(userTokensKey, TimeUnit.SECONDS);
            if (ttl == null || ttl < 0) {
                stringRedisTemplate.expire(userTokensKey, 14, TimeUnit.DAYS);
            }
            log.info("用户登录成功 - username:{}", u.getUsername());
            return Result.success(token);
        }
        log.error("用户登录失败 - 密码错误 - username:{}", u.getUsername());
        return Result.error("密码错误");
    }

    /**
     * 按主键更新用户资料（Controller 传来的 User 含 id）。
     *
     * @param user 待更新用户对象
     */
    @Override
    public void update(User user) {
        userMapper.updateById(user);
    }

    /**
     * 更新当前登录用户头像：userId 从 ThreadLocal 取，不信任前端传值。
     *
     * @param avatarUrl 头像 URL（Controller 已做 {@code @URL} 校验）
     */
    @Override
    public void updateAvatar(String avatarUrl) {
        // 身份取自 JWT claims，前端无法指定改谁的头像
        Map<String, Object> map = ThreadLocalUtil.getThreadLocal();
        Integer id = (Integer) map.get("id");
        // lambdaUpdate 拼 SET user_pic=? WHERE id=?，类型安全且只改头像一列
        userMapper.update(null,
                Wrappers.<User>lambdaUpdate()
                        .set(User::getUserPic, avatarUrl)
                        .eq(User::getId, id)
        );
    }

    /**
     * 修改密码：校验参数与新密码一致性，BCrypt 比对旧密码后加密写回，最后批量吊销该用户所有 token。
     *
     * <p><b>关键行为</b>：三步校验（非空、长度 5-16、两次一致）→ 比对旧密码 → 更新哈希 →
     * 删除 {@code user_tokens:{id}} Set 里的全部 token（改密即下线所有设备）。
     *
     * @param map 含 {@code old_pwd/new_pwd/re_pwd} 的参数表
     * @param token 请求头 JWT（供拦截器鉴权）
     * @return 空 {@link Result} 或 {@code Result.error}
     */
    @Override
    public Result updatePwd(Map<String, String> map, String token) {
        String oldPwd = map.get("old_pwd");
        String newPwd = map.get("new_pwd");
        String rePwd = map.get("re_pwd");
        // 三个参数任一缺失即拒绝，避免 null 进入后续 length() 比较抛 NPE
        if (StringUtils.isEmpty(oldPwd) || StringUtils.isEmpty(newPwd) || StringUtils.isEmpty(rePwd)) {
            log.error("用户修改密码失败 - 缺少必要参数");
            return Result.error("缺少必要参数");
        }
        if (newPwd.length() < 5 || newPwd.length() > 16) {
            log.error("用户修改密码失败 - 密码长度应在5-16之间");
            return Result.error("密码长度应在5-16之间");
        }
        if (!newPwd.equals(rePwd)) {
            log.error("用户修改密码失败 - 两次输入密码不一样");
            return Result.error("两次输入密码不一样");
        }
        // 用户 id 从 ThreadLocal 的 JWT claims 取，不接受请求体指定
        Map<String, Object> usermap = ThreadLocalUtil.getThreadLocal();
        Integer id = (Integer) usermap.get("id");
        // 只查密码与用户名两列，够比对旧密码和写日志即可
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery()
                .select(User::getPassword, User::getUsername)
                .eq(User::getId, id));

        // 旧密码比对：明文 vs 库里哈希
        if (!passwordEncoder.matches(oldPwd, user.getPassword())) {
            log.error("用户修改密码失败 - 原密码错误");
            return Result.error("原密码错误");
        }
        // 写入新密码哈希；只改 password 一列，按 id 定位
        userMapper.update(null,
                Wrappers.<User>lambdaUpdate()
                        .set(User::getPassword, passwordEncoder.encode(newPwd))
                        .eq(User::getId, id));
        log.info("用户修改密码成功 - username:{}", user.getUsername());
        //清除所有token
        // JWT 自包含、无状态，吊销靠删 Redis：先取出该用户登记的所有 token
        String userTokensKey = "user_tokens:" + id;
        Set<String> userTokens = stringRedisTemplate.opsForSet().members(userTokensKey);
        if (userTokens != null && !userTokens.isEmpty()) {
            // 批量删 token→token 的 key，使这些 token 在拦截器处立即失效
            stringRedisTemplate.delete(userTokens);
        }
        // 再删集合本身，避免残留空 Set
        stringRedisTemplate.delete(userTokensKey);
        return Result.success();
    }

    /**
     * 玩家登出：吊销当前 token，并从 user_tokens:{id} 移除该成员。
     *
     * <p><b>参数来源</b>：token 由 Controller 从 Authorization 头取，不接受请求体指定。
     *
     * <p><b>关键行为</b>：
     * <ol>
     *   <li>先 {@code parseToken} 解出 userId——需要它才能定位 Set；</li>
     *   <li>删 {@code token→token}，拦截器随后判 key 不存在即回 401；</li>
     *   <li>从 {@code user_tokens:{id}} {@code SREM} 掉该成员，避免 Set 里堆积已失效 token。</li>
     * </ol>
     *
     * <p><b>异常/边界</b>：token 过期/非法/已登出时静默返回，不抛异常——登出必须幂等，
     * 重复调用或拿着过期 token 调都不应报错。
     *
     * @param token 当前请求携带的 JWT
     */
    @Override
    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        // 先删吊销记录：即使后面解析 token 失败，这一步也已让 token 失效
        stringRedisTemplate.delete(token);
        try {
            Map<String, Object> claims = jwtUtil.parseToken(token);
            Integer userId = (Integer) claims.get("id");
            if (userId != null) {
                // SREM 而不是整删 Set：用户可能同时在别的设备登录，不能把其他 token 一起踢掉
                stringRedisTemplate.opsForSet().remove("user_tokens:" + userId, token);
            }
            log.info("用户登出成功 - userId:{}", userId);
        } catch (Exception e) {
            // token 已过期或格式非法：token→token 已删，登出目的已达成，无需报错
            log.warn("用户登出时解析 token 失败（已忽略）: {}", e.getMessage());
        }
    }

    /**
     * 判断用户名是否已存在（注册查重）。
     *
     * @param username 用户名
     * @return count>0 表示已占用
     */
    @Override
    public boolean exist(String username) {
        // selectCount 拼 SELECT COUNT(*) WHERE username=?，命中即视为已占用
        Long count = userMapper.selectCount(Wrappers.<User>lambdaQuery()
                .eq(User::getUsername, username));
        return count > 0;
    }
}
