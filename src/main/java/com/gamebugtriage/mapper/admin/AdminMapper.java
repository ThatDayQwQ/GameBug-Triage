package com.gamebugtriage.mapper.admin;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gamebugtriage.pojo.entity.admin.Admin;
import org.apache.ibatis.annotations.Mapper;

/**
 * 管理员表 Mapper —— MyBatis-Plus 的 DAO 入口。
 *
 * <p><b>空接口 ≠ 无 DB 交互</b>：接口体为空，但 {@code extends BaseMapper<Admin>} 让 MyBatis-Plus
 * 运行时生成通用 CRUD 的 SQL；表名、列名从 {@link Admin} 字段按驼峰转下划线推导，
 * 无需写 XML 或 {@code @Select}。{@code @Mapper} 让 Spring 启动时扫描注册为 Bean。
 *
 * <p>调用点集中在 {@code AdminServiceImpl.login}：用 {@code LambdaQueryWrapper} 按 username 查一条，
 * 配合 BCrypt 比对密码。当前没有管理员注册/改密接口，账号靠 SQL seed 预置。
 */
@Mapper
public interface AdminMapper extends BaseMapper<Admin> {
}
