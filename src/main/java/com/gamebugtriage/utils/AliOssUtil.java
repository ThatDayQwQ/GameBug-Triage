package com.gamebugtriage.utils;

import com.aliyun.oss.*;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyun.oss.model.PutObjectRequest;
import com.aliyun.oss.model.PutObjectResult;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * 阿里云 OSS 工具类 —— 链路 A（文档入库）第一步「把文件丢到对象存储」的执行者。
 *
 * <p>{@code DocumentServiceImpl.create} 调 {@link #uploadFile} 拿到公网直链 {@code fileUrl}，
 * 再把它连同文档元信息一起交给 Python :8000 做解析分块/向量化。五个连接参数由
 * {@code application.yml} 的 {@code aliyun.oss.*} 注入；Bean 构造后 {@code @PostConstruct} 建
 * OSSClient（V4 签名），容器关闭时 {@code @PreDestroy} 释放连接资源。
 *
 * <p><b>关键坑：OSS 公网直链</b>：{@code uploadFile} 拼出
 * {@code https://bucket.host/objectName} 直接返回，不设 ACL、不签临时 URL——
 * 依赖 bucket 公有读，拿到链接即可下载原始文档。且系统无文档下架接口，
 * OSS 对象与 MySQL 元数据、Milvus 向量都残留，形成数据残留面。
 */
@Component
public class AliOssUtil {

    /** OSS 访问域名，如 {@code https://oss-cn-xxx.aliyuncs.com}；拼直链时只截取 host 部分 */
    private String endpoint;
    /** 阿里云 AccessKey ID，与 Secret 成对，由配置注入（敏感信息，不硬编码在源码里） */
    private String accessKeyId;
    /** 阿里云 AccessKey Secret，用于 V4 签名，由配置注入 */
    private String accessKeySecret;
    /** Bucket 名，既是上传目标，也是公网直链里的子域名前缀 */
    private String bucketName;
    /** 地域（如 cn-hangzhou），构建客户端和 V4 签名都需要 */
    private String region;
    /** 真正执行上传的 SDK 客户端，{@code @PostConstruct} 建、{@code @PreDestroy} 关，生命周期与 Spring Bean 一致 */
    private OSS ossClient;

    /**
     * 构造器注入 OSS 连接参数，各参数由 {@code @Value} 从配置文件读取。
     *
     * @param endpoint        OSS 域名，{@code ${aliyun.oss.endpoint}}
     * @param accessKeyId     AccessKey ID，{@code ${aliyun.oss.access-key-id}}
     * @param accessKeySecret AccessKey Secret，{@code ${aliyun.oss.access-key-secret}}
     * @param bucketName      Bucket 名，{@code ${aliyun.oss.bucket-name}}
     * @param region          地域，{@code ${aliyun.oss.region}}
     */
    public AliOssUtil(
            @Value("${aliyun.oss.endpoint}") String endpoint,
            @Value("${aliyun.oss.access-key-id}") String accessKeyId,
            @Value("${aliyun.oss.access-key-secret}") String accessKeySecret,
            @Value("${aliyun.oss.bucket-name}") String bucketName,
            @Value("${aliyun.oss.region}") String region) {
        // 这里只做赋值；客户端等到依赖注入完成后的 init() 里再构建
        this.endpoint = endpoint;
        this.accessKeyId = accessKeyId;
        this.accessKeySecret = accessKeySecret;
        this.bucketName = bucketName;
        this.region = region;
    }

    /**
     * Bean 初始化回调：构建 OSSClient 并指定 V4 签名。
     *
     * <p>用 V4 而非默认 V1 是 SDK 对地域化签名的要求；{@code DefaultCredentialProvider}
     * 接收的 AK/SK 就是构造器注入的明文配置值。
     */
    @PostConstruct
    private void init() {

        // V4 签名：地域化签名算法，部分新 region 只接受 V4
        ClientBuilderConfiguration clientBuilderConfiguration = new ClientBuilderConfiguration();
        clientBuilderConfiguration.setSignatureVersion(SignVersion.V4);
        // 构造客户端：域名 + AK/SK + 签名配置 + 地域，四要素齐备
        this.ossClient = OSSClientBuilder.create()
                .endpoint(endpoint)
                .credentialsProvider(new DefaultCredentialProvider(accessKeyId, accessKeySecret))
                .clientConfiguration(clientBuilderConfiguration)
                .region(region)
                .build();
    }


    /**
     * 上传文件到 OSS 并返回公网访问直链。
     *
     * @param objectName 对象键，调用方生成（{@code documents/}<UUID无横线><扩展名>），避免文件名冲突
     * @param in         文件输入流，来自 {@code MultipartFile.getInputStream()}；本方法不负责 close
     * @return {@code https://bucket.host/objectName} 公网直链；无签名、无过期时间（见类级注释的坑）
     * @throws Exception SDK 上传失败时上抛，最终被 {@code DocumentServiceImpl.create} 的 catch 包成 {@link BusinessException}
     */
    public String uploadFile(String objectName, InputStream in) throws Exception {
        String url = "";

        PutObjectRequest putObjectRequest = new PutObjectRequest(bucketName, objectName, in);

        // 上传字符串。（SDK 示例注释）实际上传的是输入流；
        // result 在本实现里未使用——只关心上传是否抛异常，不读 ETag 等返回信息
        PutObjectResult result = ossClient.putObject(putObjectRequest);
        // 从 endpoint 截掉协议与路径只留 host，再拼成 bucket.host 的虚拟托管域名
        String endpointHost = endpoint.substring(endpoint.lastIndexOf("/") + 1);
        // 坑：裸拼公网直链，无 ACL / 无签名 URL——bucket 公有读即可被任何人下载
        url = "https://" + bucketName + "." + endpointHost + "/" + objectName;
        return url;
    }

    /**
     * 容器关闭回调：释放 OSSClient 持有的连接池等资源。
     */
    @PreDestroy
    public void destroy() {
        // 防御式判空：init() 未执行或构建失败时不至于 NPE
        if (ossClient != null) {
            ossClient.shutdown();
        }
    }
}
