package com.gamebugtriage.mapper.admin;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gamebugtriage.pojo.entity.admin.Document;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文档表 Mapper —— MyBatis-Plus 的 DAO 入口，链路 A（文档入库）里 document 表读写的落点。
 *
 * <p><b>空接口 ≠ 无 DB 交互</b>：接口体虽为空，但 {@code extends BaseMapper<Document>} 让
 * MyBatis-Plus 在运行时为 {@code insert / updateById / selectList / selectOne / delete} 等通用方法
 * 动态生成 SQL——表名、列名由 {@link Document} 字段按驼峰转下划线规则推导，无需写 XML 或 {@code @Select}。
 * {@code @Mapper} 则让 Spring 启动时扫描并注册为 Bean。
 *
 * <p>调用点集中在 {@code DocumentServiceImpl}：{@code baseMapper.insert(document)} 落一条
 * {@code status=0} 记录（靠自增主键回填拿到 {@code document.getId()}），
 * 随后 {@code baseMapper.updateById(document)} 回写 {@code chunkCount} 与 {@code status}；
 * 列表查询走 {@code lambdaQuery().eq(status != null, ...)}，可选按 status 过滤
 * （对应原型 documents.html 的「全部/成功/处理中/失败」）。
 *
 * <p>与 {@code LambdaQueryWrapper} 配合时可得到类型安全的条件构造器：方法引用
 * （如 {@code Document::getStatus}）在编译期校验字段名，拼错直接编译不过，
 * 而不是等 SQL 运行时才报错。注意文档列表不按用户过滤——对登录的管理员可见全部文档。
 */
@Mapper
public interface DocumentMapper extends BaseMapper<Document> {
}
