package com.gamebugtriage.mapper.common;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gamebugtriage.pojo.entity.common.BugCategory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分类字典 Mapper —— MyBatis-Plus 的 DAO 入口，玩家只读与管理端 CRUD 共用。
 *
 * <p><b>空接口 ≠ 无 DB 交互</b>：{@code extends BaseMapper<BugCategory>} 让通用 CRUD 的 SQL
 * 由 MyBatis-Plus 运行时生成；调用点在 {@code CategoryServiceImpl}，全部通过
 * {@code lambdaQuery()} / {@code baseMapper.insert/updateById} 完成，无自定义 XML。
 *
 * <p>查询场景：{@code listAll}（管理端全量）、{@code listActive}（玩家端只取 active=1）、
 * {@code create} 按 code 查重（含停用记录）。注意 code 上有唯一索引，
 * 重复 INSERT 会抛异常——同 code 的停用记录要走「恢复」路径，不直接 insert。
 */
@Mapper
public interface BugCategoryMapper extends BaseMapper<BugCategory> {
}
