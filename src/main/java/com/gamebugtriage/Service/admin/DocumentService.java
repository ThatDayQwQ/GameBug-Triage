package com.gamebugtriage.Service.admin;


import com.gamebugtriage.pojo.entity.admin.Document;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 文档元数据服务契约：把前端上传的文件落成 MySQL 记录并触发入库。
 *
 * <p><b>架构位置</b>：链路 A（同步阻塞入库）的服务抽象，实现在
 * {@code Service.impl.admin.DocumentServiceImpl}，编排 OSS 上传、MySQL 写入与 Python 分块入库。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>collectionName 前端直传</b>：签名里没有任何"用户-集合归属"约束，权限完全缺失。</li>
 *   <li><b>{@code create} 同步且无补偿</b>：中途异常会留下 {@code status=0} 僵尸记录与 OSS 孤儿对象。</li>
 *   <li><b>{@code list} 全表返回</b>：无用户/集合过滤，越权面的一部分。</li>
 * </ul>
 */
public interface DocumentService {
    /**
     * 上传并入库单个文档，返回最终落库状态的文档记录。
     *
     * <p><b>参数来源</b>：{@code file} 为前端 multipart 文件；{@code collectionName} 前端直传，
     * 实现中为空时兜底为 {@code gamebug_spec}。
     *
     * <p><b>关键行为</b>：OSS 上传 → MySQL 插 status=0 → 同步调 Python 入库 → 按 chunk_count
     * 回写 status=1/2，全程无事务。
     *
     * <p><b>异常/边界</b>：任何异常被包装成 {@code BusinessException} 抛出，全局异常处理器将其
     * 吞成 HTTP 200 的 {@code Result.error}。
     *
     * @param file 上传的文件
     * @param collectionName 目标集合名，前端直传、未校验访问权，空值兜底 gamebug_spec
     * @return 文档记录（含 status 与 chunkCount）
     */
    Document create(MultipartFile file,String collectionName);

    /**
     * 列出全部文档记录。
     *
     * <p><b>关键行为</b>：实现为 {@code baseMapper.selectList(null)}，无 WHERE 条件、无分页、
     * 无用户/集合过滤。
     *
     * @return 文档列表（全表）
     */
    List<Document> list();
}
