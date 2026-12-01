package com.gamebugtriage.Service.user;

import com.baomidou.mybatisplus.extension.service.IService;
import com.gamebugtriage.mapper.user.UserMapper;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.entity.user.User;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

/**
 * 用户体系服务契约，继承 MyBatis-Plus 的 {@link IService}{@code <User>}。
 *
 * <p><b>架构位置</b>：Java 业务层（不是纯转发层），实现在 {@code Service.impl.user.UserServiceImpl}。
 * 继承 IService 即自动获得通用 CRUD；{@code UserMapper} 虽是空接口，但 {@code extends BaseMapper}
 * 后 SQL 由 MyBatis-Plus 运行时生成，条件构造用类型安全的 {@code LambdaQueryWrapper}。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>token 明文入 Redis</b>：登录签发的 token 以 {@code token→token} 明文存 14 天，
 *       无登出接口；{@code user_tokens:{id}} Set 用于改密时批量吊销。</li>
 *   <li><b>身份取自 ThreadLocal</b>：头像/密码更新等操作的 userId 从 JWT claims 取，不接受前端指定。</li>
 * </ul>
 */
public interface UserService extends IService<User> {
    /**
     * 注册用户：密码经 BCrypt 加密后写库。
     *
     * @param username 用户名（Controller 已查重）
     * @param password 明文密码，由实现加密
     */
    //注册
    void register(String username,String password);

    /**
     * 按用户名查询用户（含密码哈希，供登录比对）。
     *
     * @param username 用户名
     * @return 用户记录；不存在返回 null
     */
    User findByUsername(String username);

    /**
     * 判定登录：BCrypt 比对密码，成功则签发 JWT 并写 Redis，失败返回错误。
     *
     * <p><b>关键行为</b>：token 明文存为 key=value（14 天），并加入 {@code user_tokens:{id}} Set
     * 以支持改密批量吊销。
     *
     * @param u 已查出的用户（含密码哈希）
     * @param password 明文密码
     * @return 成功时 data 为 JWT；密码错误返回 {@code Result.error}
     */
    Result judge(User u, String password);

    /**
     * 按主键更新用户资料。
     *
     * @param user 含 id 的用户对象
     */
    void update(User user);

    /**
     * 更新当前登录用户头像：userId 从 ThreadLocal 的 JWT claims 取。
     *
     * @param avatarUrl 头像 URL（Controller 已做 {@code @URL} 校验）
     */
    void updateAvatar(String avatarUrl);

    /**
     * 判断用户名是否已存在（注册查重）。
     *
     * @param username 用户名
     * @return 已占用返回 true
     */
    boolean exist(String username);

    /**
     * 修改密码：校验旧密码与新密码一致性，加密写回，并批量吊销该用户所有 token。
     *
     * @param map 含 {@code old_pwd/new_pwd/re_pwd} 的参数表
     * @param token 请求头中的 JWT（供拦截器鉴权）
     * @return 空 {@link Result} 或 {@code Result.error}
     */
    Result updatePwd(Map<String,String> map,String token);

    /**
     * 玩家登出：吊销当前这一个 token（删 Redis 的 token→token，并从 user_tokens:{id} 移除）。
     *
     * <p><b>参数来源</b>：{@code token} 由 Controller 从 {@code Authorization} 请求头取，
     * 不接受请求体指定——否则可以伪造别人的 token 把他人踢下线。
     *
     * <p><b>关键行为</b>：JWT 无状态，服务端无法"让 token 失效"，只能删 Redis 里那条吊销记录；
     * 删掉后 {@code UserJwtInterceptor} 判 key 不存在即回 401。
     * 同时从 {@code user_tokens:{id}} Set 里 {@code SREM} 该成员，避免 Set 里堆过期 token。
     *
     * <p><b>异常/边界</b>：token 已过期/已登出/格式非法时不抛异常，静默返回——
     * 登出应当幂等，重复调用不应报错。
     *
     * @param token 当前请求携带的 JWT（来自 Authorization 头）
     */
    void logout(String token);
}
