package com.gamebugtriage.pojo.entity.admin;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理员实体 —— 对应 MySQL {@code admin} 表，是管理端「登录鉴权」的数据基础。
 *
 * <p>登录链路：{@code AdminServiceImpl.login} 按用户名查出记录 →
 * {@code BCryptPasswordEncoder.matches} 比对密码 → 签发带 {@code role=ADMIN} 的 JWT，
 * 用同一套 {@link com.gamebugtriage.utils.JwtUtil} 与玩家体系隔离角色。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>password 标 {@code @JsonIgnore}</b>：避免 BCrypt 哈希随响应外泄；
 *       同理 Jackson 反序列化请求体时也忽略该字段，改密必须走专用接口而非通用 update。</li>
 *   <li><b>status=0 禁止登录</b>：Service 层显式判断，禁用账号即使密码正确也不放行。</li>
 * </ul>
 */
@Data
public class Admin {
    /** 主键，数据库自增；登录成功后作为 JWT claim {@code id} 写入，供确认工单时记录 confirmed_by */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录账号，全局唯一（数据库唯一索引兜底） */
    private String username;

    /** BCrypt 密文，绝不存明文；{@code @JsonIgnore} 阻止它出现在任何 JSON 响应里 */
    @JsonIgnore
    private String password;

    /** 显示名，管理台右上角展示 */
    private String name;

    /** 0=禁用，1=启用；禁用账号不能登录 */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
