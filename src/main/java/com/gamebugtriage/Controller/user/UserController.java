package com.gamebugtriage.Controller.user;

import com.gamebugtriage.Service.user.UserService;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.entity.user.User;

import com.gamebugtriage.utils.ThreadLocalUtil;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.URL;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;


/**
 * 用户体系入口 · Java 业务层（区别于纯转发的 Agent/Document）。
 *
 * <p>负责注册、登录、个人信息查询与更新、头像与密码修改。身份链路：登录成功后签发 JWT 并返回
 * 前端，后续请求由 UserJwtInterceptor 校验并解析 claims 注入 {@link ThreadLocalUtil}，本类从
 * ThreadLocal 取 {@code id/username}，<b>不信任请求体里的用户标识</b>。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>token 明文入 Redis</b>：登录时把 token 作为 key 和 value 明文写入，14 天过期，
 *       无登出/吊销接口；拦截器只判 key 是否存在、不比对 value（见 UserServiceImpl）。</li>
 *   <li><b>JWT 存 Redis 的意义</b>：token 自包含 {@code {id, username}}，Redis 中
 *       {@code token→token} 只回答"是否被吊销"，并配合 {@code user_tokens:{id}} Set 支持改密时批量吊销。</li>
 *   <li><b>参数校验与全局异常</b>：类上标了 {@code @Validated} + 方法参数 {@code @Pattern/@URL}，
 *       但全局 {@code @ExceptionHandler(Exception.class)} 会把校验异常也吞成 HTTP 200 + {@code code:1}。</li>
 * </ul>
 */
@RestController
@RequestMapping("/user")
@Validated
public class UserController {

    /** 用户业务逻辑：注册/登录/JWT 签发/Redis token 管理/资料更新 */
    @Autowired
    private UserService userService;


    /**
     * 注册新用户：先查重，未占用才写入。
     *
     * <p><b>参数来源</b>：{@code username/password} 来自请求参数，受 {@code @Pattern("^\\S{5,16}$")}
     * 约束（5-16 位非空白字符）；密码在 Service 层经 BCrypt 加密后入库。
     *
     * <p><b>关键行为</b>：{@code exist} 为 false 才调用 {@code register}，避免用户名重复。
     *
     * @param username 用户名（5-16 位非空白）
     * @param password 明文密码（5-16 位非空白，Service 层加密）
     * @return 成功空 {@link Result}，用户名被占用返回 {@code Result.error}
     */
    // 注册：查重 → 写入；@Pattern 只拦格式，查重在 Service 的 exist() 里做
    @PostMapping("/register")
    public Result register(@Pattern(regexp = "^\\S{5,16}$") String username, @Pattern(regexp = "^\\S{5,16}$") String password) {
        boolean exist = userService.exist(username);
        // 未占用才注册；已被占用直接回错误，不进入写库
        if (!exist) {
            userService.register(username, password);
            return Result.success();
        } else {
            return Result.error("用户名已被占用！");
        }
    }

    /**
     * 登录：先按用户名查库，再把校验交给 Service 的密码比对与 JWT 签发。
     *
     * <p><b>参数来源</b>：{@code username/password} 来自请求参数，受 {@code @Pattern} 约束。
     *
     * <p><b>关键行为</b>：用户不存在直接返回错误；存在则调用 {@link UserService#judge}，
     * 后者用 BCrypt 比对密码，成功时签 JWT 并以明文写入 Redis（key=value=token，14 天）。
     *
     * @param username 用户名
     * @param password 明文密码
     * @return 成功时 data 为 JWT token 字符串；用户不存在或密码错误返回 {@code Result.error}
     */
    @PostMapping("/login")
    public Result<String> login(@Pattern(regexp = "^\\S{5,16}$") String username, @Pattern(regexp = "^\\S{5,16}$") String password) {
        User loginUser = userService.findByUsername(username);
        // 用户不存在，没必要做密码比对，直接回错误
        if (loginUser == null) {
            return Result.error("用户不存在");
        }
        // 密码比对 + JWT 签发 + token 入 Redis（明文、14 天）都在 judge 里完成
        return userService.judge(loginUser, password);
    }

    /**
     * 查询当前登录用户的信息。
     *
     * <p><b>参数来源</b>：username 不取请求参数，而是从 {@link ThreadLocalUtil} 的 JWT claims 中取，
     * 前端无法伪造；下方保留的两行注释是改造前"从 token 参数直接解析"的旧写法。
     *
     * @return 包装在 {@link Result} 中的 {@link User} 记录
     */
    @GetMapping("/userinfo")
    public Result<User> userinfo() {
//        Map<String, Object> map = JwtUtil.parseToken(token);
//        String username = (String) map.get("username");
        // 改为读 ThreadLocal：身份由拦截器解析 JWT 后注入，避免信任前端传来的 token 参数
        Map<String, Object> map = ThreadLocalUtil.getThreadLocal();
        String username = (String) map.get("username");
        User user = userService.findByUsername(username);
        return Result.success(user);
    }

    /**
     * 更新个人信息：请求体绑定为 {@link User}，由 MyBatis-Plus 按主键更新。
     *
     * <p><b>参数来源</b>：{@code user} 是 {@code @RequestBody} 且带 {@code @Validated} 的 JSON。
     *
     * <p><b>异常/边界</b>：校验失败会被全局异常处理器吞成 HTTP 200 + {@code code:1}。
     *
     * @param user 待更新的用户对象（含 id 主键）
     * @return 空 {@link Result}
     */
    @PutMapping("/update")
    public Result update(@RequestBody @Validated User user) {
        userService.update(user);
        return Result.success();
    }

    /**
     * 更新头像：URL 由 {@code @URL} 校验后，写入当前登录用户的 user_pic 字段。
     *
     * <p><b>参数来源</b>：{@code avatarUrl} 来自请求参数；用户 id 从 ThreadLocal 的 JWT claims 取，
     * 不接受前端指定，防止改他人资料。
     *
     * @param avatarUrl 头像 URL（须通过 {@code @URL} 格式校验）
     * @return 空 {@link Result}
     */
    @PatchMapping("/updateAvatar")
    public Result updateAvatar(@RequestParam @URL String avatarUrl) {
        userService.updateAvatar(avatarUrl);
        return Result.success();
    }

    /**
     * 修改密码：旧/新/确认密码放在请求体 Map 中，token 从 Authorization 头取。
     *
     * <p><b>关键行为</b>：Service 校验参数与新密码一致性、BCrypt 比对旧密码、加密写入新密码，
     * 最后删除 {@code user_tokens:{id}} Set 里的全部 token 实现批量吊销（改密即下线所有设备）。
     *
     * <p><b>异常/边界</b>：token 以请求头传入，配合拦截器要求"已登录"。
     *
     * @param params 含 {@code old_pwd/new_pwd/re_pwd} 的请求体
     * @param token Authorization 请求头中的 JWT
     * @return 空 {@link Result}，校验失败返回 {@code Result.error}
     */
    @PatchMapping("/updatePwd")
    public Result updatePwd(@RequestBody Map<String, String> params, @RequestHeader("Authorization") String token) {
        return userService.updatePwd(params, token);
    }

    /**
     * 玩家登出：吊销当前 token。
     *
     * <p><b>参数来源</b>：token 从 {@code Authorization} 请求头取，不接受请求体指定——
     * 否则可以拿别人的 token 把他人踢下线。
     *
     * <p><b>关键行为</b>：JWT 无状态，服务端无法让 token 本身失效，只能删 Redis 里那条吊销记录；
     * 删掉后拦截器判 key 不存在即回 401。同时从 {@code user_tokens:{id}} 移除该成员，
     * 避免 Set 里堆积已失效 token。
     *
     * <p><b>异常/边界</b>：本接口<b>不</b>加入拦截器白名单——必须先通过拦截器拿到合法 token
     * 才能吊销它。token 过期/已登出时 Service 静默返回，登出是幂等操作。
     *
     * @param token Authorization 请求头中的 JWT
     * @return 空 {@link Result}
     */
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader("Authorization") String token) {
        userService.logout(token);
        return Result.success();
    }
}
