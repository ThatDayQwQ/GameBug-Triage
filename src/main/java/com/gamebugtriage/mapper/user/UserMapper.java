package com.gamebugtriage.mapper.user;

import com.gamebugtriage.pojo.entity.user.User;
import org.apache.ibatis.annotations.Mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 用户表 Mapper —— MyBatis-Plus 的 DAO 入口，用户体系（注册 / 登录 / 改密 / 头像）的持久化落点。
 *
 * <p><b>空接口 ≠ 无 DB 交互</b>：接口体为空，但 {@code extends BaseMapper<User>} 让 MyBatis-Plus
 * 运行时生成通用 CRUD 的 SQL；表名、列名从 {@link User} 字段按驼峰转下划线推导，
 * {@code @Mapper} 让 Spring 启动时扫描注册。
 *
 * <p><b>{@code LambdaQueryWrapper} 是类型安全的条件构造器</b>：{@code UserServiceImpl} 里
 * {@code Wrappers.<User>lambdaQuery().eq(User::getUsername, username)} 用方法引用代替字符串列名，
 * 字段名写错在编译期就会暴露，而不是 SQL 运行时才报错；{@code select(...)} 可显式收窄查询列，
 * 例如登录查询只取 id / username / password / userPic / nickname。
 *
 * <p>关键坑：{@code insert} 后靠 {@code IdType.AUTO} 自增主键回填拿到 {@code user.getId()}，
 * 该 id 随即成为 JWT claim 与 Redis 吊销集合 key（{@code user_tokens:{id}}）的一部分；
 * 本 Mapper 自身不做任何鉴权，越权防护完全依赖上层 Interceptor / Service。
 */
@Mapper
public interface UserMapper extends BaseMapper<User>{
}
