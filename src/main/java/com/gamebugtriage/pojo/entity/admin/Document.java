package com.gamebugtriage.pojo.entity.admin;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档元数据实体 —— 对应 MySQL {@code document} 表，贯通链路 A（文档入库，同步阻塞）。
 *
 * <p>一条记录代表用户上传的一份原始文件：Java 先把文件传到 OSS 拿到公网直链并落一条
 * {@code status=0} 的记录，再同步 POST Python :8000 做解析分块/向量化，按返回的
 * {@code chunk_count} 回写 {@code status=1}（成功）或 {@code status=2}（失败）。
 *
 * <p><b>关键坑</b>：整条链路同步、无事务、无补偿——调用 Python 那一步抛异常时，
 * 会留下 {@code status=0} 的僵尸记录，OSS 上还留着无人清理的孤儿对象。
 * 另外 {@code fileUrl} 是 OSS 公网直链（bucket 公有读、无签名 URL），拿到链接即可下载原始文档。
 */
@Data
public class Document {
    /** 主键，{@code IdType.AUTO} 表示数据库自增；{@code baseMapper.insert} 后 {@code document.getId()} 即可拿到回填的自增 ID，用于后续 ingest 请求 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 文档标题，取自上传文件的原始文件名（{@code MultipartFile.getOriginalFilename()}），{@code @NotEmpty} 要求非空串 */
    @NotEmpty
    private String title;
    /** 原始文件名，取自上传文件；同时作为 Python ingest 的 {@code file_name} 参数透传 */
    @NotEmpty
    private String fileName;
    /**
     * 文件公网直链，由 {@code AliOssUtil.uploadFile} 拼接而成（{@code https://bucket.host/objectName}）。
     * 不设 ACL / 签名 URL，依赖 bucket 公有读——拿到链接即可下载原始文档，是已知安全坑；
     * 同时作为 Python ingest 的 {@code file_url}，Python 侧据此回源下载文件。
     */
    @NotEmpty
    private String fileUrl;
    /** 文件扩展名（去掉前导点），由原始文件名截取；作为 Python ingest 的 {@code file_type} 决定解析策略 */
    private String fileType;
    /** 文件大小（字节），来自 {@code MultipartFile.getSize()} */
    private Long fileSize;
    /**
     * 入库状态：0=待处理（OSS 已上传、MySQL 已落库、Python 未处理）、1=入库成功、2=入库失败。
     * 关键坑：调用 Python 抛异常时不走 2 而停留在 0，形成僵尸记录（见类级注释）。
     */
    private Integer status;
    /**
     * Milvus 知识库集合名（向量隔离单位），来自前端直传；为空时 {@code DocumentServiceImpl.create}
     * 兜底为 {@code gamebug_spec}。Java 不校验用户对该集合的访问权限 → 横向越权风险。
     */
    private String collectionName;
    /** 分块数，Python :8000 入库成功后返回的 {@code chunk_count}，回写本表用于核对入库结果 */
    private Integer chunkCount;
    /** 记录创建时间，落库前由 {@code LocalDateTime.now()} 赋值 */
    private LocalDateTime createTime;
    /** 记录更新时间，首次落库与入库状态回写时各赋值一次（都在同步链路内完成） */
    private LocalDateTime updateTime;
}
