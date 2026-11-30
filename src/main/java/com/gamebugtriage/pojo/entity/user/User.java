package com.gamebugtriage.pojo.entity.user;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户实体 —— 对应 MySQL {@code user} 表，是 Java 业务层「用户体系 + JWT 鉴权」的数据基础。
 *
 * <p>登录链路：{@code UserServiceImpl.findByUsername} 用 {@code LambdaQueryWrapper} 按用户名查出记录 →
 * {@code BCryptPasswordEncoder.matches} 比对密码 → 把 {@code {id, username, role=USER}} 装进 JWT claims 签发 token，
 * 同时以 {@code token→token} 和 {@code user_tokens:{id}} Set 两种结构写入 Redis（均 14 天）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>password 标 {@code @JsonIgnore}</b>：避免 BCrypt 哈希随 {@code /userinfo}
 *       响应泄漏，但 Jackson 反序列化请求体（{@code /user/update}）时同样忽略它——改密码必须走
 *       {@code /user/updatePwd}；</li>
 *   <li><b>role=USER claim</b>：P1 起 claims 多带一个 role，玩家拦截器据此放行 {@code /user/**}、
 *       挡住管理端；老 token 无 role 由拦截器按 USER 兼容；</li>
 *   <li><b>email 字段已删除</b>：旧项目遗留字段，本场景用不到，实体与 user 表均已移除（P1-T3），
 *       {@code /userinfo} 不再返回该字段；</li>
 *   <li><b>token 明文入 Redis、无登出接口</b>：只有改密时才按 Set 批量吊销。</li>
 * </ul>
 */
@Data

public class User {
    /** 主键，数据库自增；登录成功后作为 JWT claim {@code id} 写入 token，后续从 ThreadLocal 取出用于身份识别与归属判断 */
    @TableId(type = IdType.AUTO)
    private Integer id;
    /** 登录用户名，注册时由 Controller 层的 {@code @Pattern} 校验（5~16 位非空白字符）；登录查询与 JWT claim {@code username} 都用它 */
    private String username;
    /**
     * BCrypt 哈希密码（注册/改密时经 {@code passwordEncoder.encode} 后入库，绝不存明文）。
     * {@code @JsonIgnore} 阻止它出现在 {@code /userinfo} 等 JSON 响应里，也让请求体反序列化忽略该字段——
     * 想改密码必须走 {@code /user/updatePwd}，不能靠 {@code /user/update} 覆盖。
     */
    @JsonIgnore
    private String password;
    /** 用户昵称，{@code @NotEmpty} 加 1~10 位非空白字符的格式校验，随 {@code /userinfo} 返回给前端 */
    @NotEmpty
    @Pattern(regexp = "^\\S{1,10}$")
    private String nickname;

    /** 头像 URL，由 {@code /user/updateAvatar} 按 ThreadLocal 中的当前用户 id 单独更新 */
    private String userPic;
    /** 记录创建时间，注册逻辑未显式赋值，随 {@code /userinfo} 返回 */
    private LocalDateTime createTime;
    /** 记录更新时间，随 {@code /userinfo} 返回 */
    private LocalDateTime updateTime;
}
