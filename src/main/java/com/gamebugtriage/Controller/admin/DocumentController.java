package com.gamebugtriage.Controller.admin;

import com.gamebugtriage.Service.admin.DocumentService;
import com.gamebugtriage.pojo.entity.admin.Document;
import com.gamebugtriage.pojo.Result;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 文档入库入口（链路 A · 同步阻塞）· Java 转发层的 Controller。
 *
 * <p>链路：{@code POST /document/upload} → {@link #upload} → {@link DocumentService#create}：
 * collectionName 空则回落 {@code gamebug_spec} → OSS 上传得公网直链 → MySQL 插 {@code status=0}
 * 记录 → 同步 POST Python {@code /documents/ingest} 等 {@code chunk_count} → 回写
 * {@code status=1}（成功）/ {@code status=2}（失败）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>collectionName 前端直传</b>：本接口把它原样交给 Service，只保证"已登录"，
 *       不校验"用户是否有权访问该集合"，Python 侧同样不校验 → 横向越权风险；
 *       对比 userId 由 JWT 取、前端伪造不了。</li>
 *   <li><b>全程同步、无事务、无补偿</b>：下游入库抛异常时会留下 {@code status=0} 僵尸记录
 *       与 OSS 孤儿对象（详见 DocumentServiceImpl）。</li>
 *   <li><b>OSS 公网直链</b>：入库返回的 fileUrl 是 bucket 公网可读直链，拿到链接即可下载原文。</li>
 * </ul>
 */
@RestController
@RequestMapping("/document")
public class DocumentController {
    /** 文档入库/列表服务：编排 OSS、MySQL 与 Python 的整条同步入库链路 */
    @Autowired
    private DocumentService documentService;

    /**
     * 上传单个文档并触发入库，返回落库后的文档元数据。
     *
     * <p><b>参数来源</b>：{@code file} 为 multipart 文件；{@code collectionName} 由前端直接给出
     * （未校验访问权，空值由 Service 兜底为 {@code gamebug_spec}）。
     *
     * <p><b>关键行为</b>：委托 {@link DocumentService#create}，整条入库链路同步阻塞，
     * 直到 Python 返回 {@code chunk_count} 并回写状态后才响应。
     *
     * <p><b>异常/边界</b>：下游失败经 Service 抛 {@code BusinessException}，再由全局异常处理器
     * 吞成 HTTP 200 + {@code code:1} 的 {@code Result.error}。
     *
     * @param file 前端上传的文件（multipart）
     * @param collectionName 目标知识库集合名，前端直传，未做归属校验
     * @return 包装在 {@link Result} 中的文档记录（含最终 status 与 chunkCount）
     */
    @PostMapping("/upload")
    public Result<Document> upload(@RequestParam("file") MultipartFile file,String collectionName) {
        // 只做转发，不做集合访问权校验；collectionName 的空值兜底下沉到 DocumentServiceImpl
        return Result.success(documentService.create(file,collectionName));
    }

    /**
     * 列出文档记录。
     *
     * <p><b>关键行为</b>：直接走 {@link DocumentService#list}，其底层是 MyBatis-Plus 的
     * {@code selectList(null)}——无 WHERE 条件，返回全表；当前实现同样不带用户维度过滤。
     *
     * @return 包装在 {@link Result} 中的文档列表
     */
    @GetMapping("/list")
    public Result<List<Document>> list() {
        // 全表查询，不按当前登录用户或 collectionName 过滤（越权面的一部分）
        return Result.success(documentService.list());
    }
}
