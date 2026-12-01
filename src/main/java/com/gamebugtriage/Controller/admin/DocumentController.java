package com.gamebugtriage.Controller.admin;

import com.gamebugtriage.Service.admin.DocumentService;
import com.gamebugtriage.pojo.entity.admin.Document;
import com.gamebugtriage.pojo.Result;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 知识库文档入口（链路 A · 同步阻塞）· Java 转发层的 Controller。
 *
 * <p>链路：{@code POST /document/upload} → {@link #upload} → {@link DocumentService#create}：
 * OSS 上传得公网直链 → MySQL 插 {@code status=0} 记录 → 同步 POST Python
 * {@code /documents/ingest} 等 {@code chunk_count} → 回写 {@code status=1}（成功）/ {@code status=2}（失败）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>目标集合已固定为 gamebug_spec</b>：P5 起 upload 不再接收 collectionName，
 *       从入口消掉「前端指定集合」的横向越权面；知识库文档只服务于分类判定规范。</li>
 *   <li><b>全程同步、无事务、无补偿</b>：下游入库抛异常时会留下 {@code status=0} 僵尸记录
 *       与 OSS 孤儿对象（详见 DocumentServiceImpl）。</li>
 *   <li><b>OSS 公网直链</b>：fileUrl 是 bucket 公网可读直链，拿到链接即可下载原文（方案 A）。</li>
 *   <li><b>三个接口都由 AdminJwtInterceptor 保护</b>：WebConfig 已把 {@code /document/**}
 *       注册到管理员拦截器，非 ADMIN token 一律 403。</li>
 * </ul>
 */
@RestController
@RequestMapping("/document")
public class DocumentController {
    /** 文档入库/列表/详情服务：编排 OSS、MySQL 与 Python 的整条同步入库链路 */
    @Autowired
    private DocumentService documentService;

    /**
     * 上传单个文档并触发入库，返回落库后的文档元数据。
     *
     * <p><b>参数来源</b>：{@code file} 为 multipart 文件；目标集合由 Service 固定为
     * {@code gamebug_spec}，前端无法指定。
     *
     * <p><b>关键行为</b>：委托 {@link DocumentService#create}，整条入库链路同步阻塞，
     * 直到 Python 返回 {@code chunk_count} 并回写状态后才响应。
     *
     * <p><b>异常/边界</b>：下游失败经 Service 抛 {@code BusinessException}，再由全局异常处理器
     * 吞成 HTTP 200 + {@code code:1} 的 {@code Result.error}。
     *
     * @param file 前端上传的文件（multipart）
     * @return 包装在 {@link Result} 中的文档记录（含最终 status 与 chunkCount）
     */
    @PostMapping("/upload")
    public Result<Document> upload(@RequestParam("file") MultipartFile file) {
        // 不再接收 collectionName：集合固定为规范库，越权面在入口就消掉
        return Result.success(documentService.create(file));
    }

    /**
     * 列出文档记录，可按 status 筛选。
     *
     * <p><b>关键行为</b>：status 可选，对应原型 documents.html 的
     * 「全部 / 成功 / 处理中 / 失败」筛选按钮；不传则返回全部。
     *
     * @param status 文档状态 0=处理中 / 1=成功 / 2=失败；null 表示全部
     * @return 包装在 {@link Result} 中的文档列表
     */
    @GetMapping("/list")
    public Result<List<Document>> list(@RequestParam(required = false) Integer status) {
        return Result.success(documentService.list(status));
    }

    /**
     * 查询单个文档详情，供管理端详情弹窗与「下载文档」使用。
     *
     * <p><b>参数来源</b>：path 变量 id。
     *
     * <p><b>关键行为</b>：返回实体里的 {@code fileUrl} 是 OSS 公网直链，前端新窗口打开即下载
     * （方案 A：无鉴权、无有效期）。{@code status} 与 {@code chunkCount} 用于详情页展示
     * 「处理中 / 入库成功 / 入库失败」。
     *
     * <p><b>异常/边界</b>：文档不存在时 Service 抛 {@code BusinessException("文档不存在")}，
     * 对外仍是 HTTP 200 + code:1。
     *
     * @param id 文档主键（path 变量）
     * @return 包装在 {@link Result} 中的文档记录
     */
    @GetMapping("/{id}")
    public Result<Document> detail(@PathVariable Long id) {
        return Result.success(documentService.getById(id));
    }
}
