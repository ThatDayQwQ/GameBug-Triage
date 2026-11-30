package com.gamebugtriage.Service.impl.admin;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gamebugtriage.Service.common.AgentService;
import com.gamebugtriage.Service.admin.DocumentService;
import com.gamebugtriage.mapper.admin.DocumentMapper;
import com.gamebugtriage.pojo.entity.admin.Document;
import com.gamebugtriage.utils.AliOssUtil;
import com.gamebugtriage.utils.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 文档同步入库链路的核心实现（链路 A）。
 *
 * <p>完整流程：collectionName 空 → {@code gamebug_spec} → OSS 上传得公网直链 fileUrl →
 * MySQL 插一条 {@code status=0} 记录 → 经 {@link AgentService#ingestDocument} 用 RestClient
 * <b>同步</b> POST Python {@code /documents/ingest} 等 {@code chunk_count} → 按结果回写
 * {@code status=1}（成功）/ {@code status=2}（失败）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>全程同步、无事务、无补偿</b>：步骤 4 抛异常时不会回滚，留下 {@code status=0}
 *       僵尸记录 + OSS 孤儿对象，这是本链路最严重的问题。</li>
 *   <li><b>OSS 公网直链</b>：{@code AliOssUtil.uploadFile} 拼的是 bucket 公网可读直链，
 *       无签名/ACL，拿到链接即可下载原始文档。</li>
 *   <li><b>collectionName 前端直传</b>：这里只做"空值兜底"，从不校验用户是否有权访问该集合
 *       （横向越权 P0）；对比 userId 由 JWT 取、前端伪造不了。</li>
 *   <li><b>Mapper 空接口 ≠ 无 DB 交互</b>：{@code DocumentMapper} 空接口继承 {@code BaseMapper}，
 *       SQL 由 MyBatis-Plus 运行时生成；{@code insert} 后 {@code document.getId()} 能取到值，
 *       靠的是自增主键回填。</li>
 * </ul>
 */
@Service
public class DocumentServiceImpl extends ServiceImpl<DocumentMapper, Document> implements DocumentService {

    /** OSS 上传工具：产出公网可读直链 fileUrl（无签名、无 ACL） */
    @Autowired
    private AliOssUtil aliOssUtil;

    /** 到 Python 的 Agent 转发服务：链路尾段的分块入库调用经它同步发出 */
    @Autowired
    private AgentService agentService;

    /**
     * 上传并入库单个文档，返回带最终状态的文档记录。
     *
     * <p><b>参数来源</b>：{@code file} 为前端 multipart 文件；{@code collectionName} 前端直传，
     * 本方法只兜空值，不做归属校验。
     *
     * <p><b>关键行为</b>：OSS 上传 → MySQL 插 status=0 → 同步调 Python 入库 → 回写
     * status=1/2；全程包在一个 try 里，无事务、无补偿。
     *
     * <p><b>异常/边界</b>：任何异常被包装成 {@code BusinessException} 抛出，此时已插入的
     * status=0 记录不会回滚（僵尸记录），OSS 上的对象也不会清理（孤儿对象）。
     *
     * @param file 上传的文件
     * @param collectionName 目标集合名，前端直传、未校验访问权，空则兜底 gamebug_spec
     * @return 文档记录（含最终 status 与 chunkCount）
     */
    @Override
    public Document create(MultipartFile file,String collectionName) {
        // 提到 try 外：异常路径的 catch 里要靠它把已落库的记录回写成失败态
        Document document = null;
        try {
            // 空集合名兜底为默认集合，与 chatStream 漏 @Valid 导致的 Map.of NPE 形成对比
            if (collectionName == null || collectionName.isBlank()) {
                collectionName = "gamebug_spec";
            }
            String originalFilename = file.getOriginalFilename();
            String extension = "";
            // 取扩展名（含点）；无文件名或无点则留空，避免后面拼出 ".null" 之类的脏后缀
            if (originalFilename != null && originalFilename.contains(".")) {
                extension = originalFilename.substring(originalFilename.lastIndexOf("."));
            }
            // OSS 对象名用随机 UUID 去横线，避免同名覆盖与可猜测
            String objectName = "documents/" + UUID.randomUUID().toString().replace("-", "") + extension;
            // 上传得到公网直链：拿到链接即可下载原文（bucket 公有读，无签名 URL）
            String fileUrl = aliOssUtil.uploadFile(objectName, file.getInputStream());
            document = new Document();
            document.setTitle(originalFilename);
            document.setFileName(originalFilename);
            document.setFileUrl(fileUrl);
            // 扩展名去掉点入库（如 "pdf"），与 Python 侧按类型解析对齐
            document.setFileType(extension.replace(".", ""));
            document.setFileSize((long) file.getSize());
            // status=0：待处理。此时 OSS 已有对象，但 Python 还没入库
            document.setStatus(0);
            document.setCollectionName(collectionName);
            document.setCreateTime(LocalDateTime.now());
            document.setUpdateTime(LocalDateTime.now());
            // 先插入 status=0 记录；insert 后主键自增回填，下面 getId() 才有值
            baseMapper.insert(document);
            // 同步阻塞调用 Python 入库：整条链路在这里等待，无超时兜底/无事务/无补偿
            Integer chunkCount = agentService.ingestDocument(
                    document.getId(),
                    document.getFileUrl(),
                    document.getFileName(),
                    document.getFileType(),
                    document.getCollectionName()
            );
            // chunkCount 非 null（success=true）→ 入库成功，回写分块数并置 status=1
            if (chunkCount != null) {
                document.setChunkCount(chunkCount);
                document.setStatus(1);
            } else {
                // 下游失败/异常 → 置 status=2（入库失败），但 OSS 对象与 status=0 的历史不会回滚
                document.setStatus(2);
            }
            document.setUpdateTime(LocalDateTime.now());
            // 按主键回写最终状态：若上面抛异常，这行不会执行，留下 status=0 僵尸记录
            baseMapper.updateById(document);
            return document;
        } catch (Exception e) {
            // 补偿：若已落库（insert 成功），强制回写 status=2，避免记录永久卡在 status=0 僵尸态。
            // 注意：OSS 孤儿对象仍未清理（外部系统，本地事务管不到），属已知残留。
            if (document != null && document.getId() != null) {
                try {
                    document.setStatus(2);
                    document.setUpdateTime(LocalDateTime.now());
                    baseMapper.updateById(document);
                } catch (Exception ignored) {
                    // 回写失败不能掩盖原始异常
                }
            }
            throw new BusinessException(e.getMessage());
        }
    }

    /**
     * 列出文档记录。
     *
     * <p><b>关键行为</b>：{@code selectList(null)} 无 WHERE 条件，返回全表；不按当前用户或
     * collectionName 过滤，越权面的一部分。
     *
     * @return 文档列表（全表）
     */
    @Override
    public List<Document> list() {
        // null 条件 = 不过滤，全表返回
        return baseMapper.selectList(null);
    }

}
