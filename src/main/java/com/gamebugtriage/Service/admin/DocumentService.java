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
 *   <li><b>collectionName 已固定为 gamebug_spec</b>：P5 起 {@code create} 不再接收集合名，
 *       统一写进规范库，从入口消掉「前端指定集合」的越权面。知识库文档只服务于
 *       分类判定规范，玩家附件另走本地 {@code uploads/}。</li>
 *   <li><b>{@code create} 同步且无补偿</b>：中途异常会留下 {@code status=0} 僵尸记录与 OSS 孤儿对象。</li>
 *   <li><b>{@code list} 全表返回</b>：无分页；演示级数据量可接受。</li>
 * </ul>
 */
public interface DocumentService {
    /**
     * 上传并入库单个文档，返回最终落库状态的文档记录。
     *
     * <p><b>参数来源</b>：{@code file} 为前端 multipart 文件；目标集合名由实现内固定为
     * {@code gamebug_spec}，不再从请求传入。
     *
     * <p><b>关键行为</b>：OSS 上传 → MySQL 插 status=0 → 同步调 Python 入库 → 按 chunk_count
     * 回写 status=1/2，全程无事务。
     *
     * <p><b>异常/边界</b>：任何异常被包装成 {@code BusinessException} 抛出，全局异常处理器将其
     * 吞成 HTTP 200 的 {@code Result.error}。
     *
     * @param file 上传的文件
     * @return 文档记录（含 status 与 chunkCount）
     */
    Document create(MultipartFile file);

    /**
     * 列出文档记录，可按 status 筛选。
     *
     * <p><b>参数来源</b>：{@code status} 来自 {@code GET /document/list} 的可选 query 参数。
     *
     * <p><b>关键行为</b>：{@code status} 为 null 时不过滤（全表），否则按 status 精确匹配。
     * 对应原型 documents.html 的「全部 / 成功 / 处理中 / 失败」筛选按钮
     * （0=处理中、1=成功、2=失败）。
     *
     * @param status 文档状态：0/1/2；null 表示全部
     * @return 文档列表
     */
    List<Document> list(Integer status);

    /**
     * 按主键查询文档详情，供管理端详情弹窗展示与「下载文档」使用。
     *
     * <p><b>参数来源</b>：Controller 的 path 变量 id。
     *
     * <p><b>关键行为</b>：{@code selectById} 直接返回实体；{@code fileUrl} 是 OSS 公网直链，
     * 前端新窗口打开即可下载（方案 A，无鉴权、无有效期）。
     *
     * <p><b>异常/边界</b>：文档不存在抛 {@code BusinessException("文档不存在")}。
     *
     * @param id 文档主键
     * @return 文档记录（含 fileUrl / status / chunkCount）
     */
    Document getById(Long id);
}
