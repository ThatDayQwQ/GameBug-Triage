package com.gamebugtriage.utils;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 玩家反馈附件存储工具 —— 把 multipart 文件写到本地 ./uploads，返回可访问的 URL 元信息。
 *
 * <p>链路：{@code FeedbackServiceImpl.submit} → {@link #saveAll(List)} → 逐个写磁盘 →
 * 返回 {@code [{name,url,type}]} 列表，存进 {@code bug_ticket.attachments_json}。
 * 前端用 {@code <img src=url>} / {@code <video src=url>} 直接加载（由 WebConfig 的 /uploads/** 映射）。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>扩展名白名单</b>：只放行图片与常见视频，防止上传 jsp/php 等可执行文件；
 *       大小写统一转小写再判断。</li>
 *   <li><b>文件名用 UUID</b>：去掉横线，防重名覆盖、防猜测；原始文件名只作为 name 返回给前端展示。</li>
 *   <li><b>本地存储是演示级方案</b>：换机器部署要连 uploads 目录一起搬；
 *       生产应改 OSS（见设计文档 13.1）；知道 URL 即可访问，无鉴权（见 13.4）。</li>
 *   <li><b>单文件保存失败直接抛异常</b>：不落半条工单——调用方在 insert 之前调用本方法，
 *       任一文件失败整次提交失败，玩家重试。</li>
 * </ul>
 */
@Component
public class FileStorageUtil {

    /** 允许的图片/视频扩展名（小写，不含点） */
    private static final Set<String> ALLOWED_EXT = Set.of(
            "jpg", "jpeg", "png", "webp", "gif", "mp4", "mov");

    /** 附件存储目录，对应 application.yml 的 app.upload-dir */
    @Value("${app.upload-dir:./uploads}")
    private String uploadDir;

    /**
     * 保存一组附件到本地磁盘。
     *
     * <p><b>参数来源</b>：玩家反馈表单的 multipart 文件数组（可为空）。
     *
     * <p><b>关键行为</b>：目录不存在则创建；每个文件校验扩展名 → 生成 UUID 文件名 →
     * write 到 uploadDir → 返回元信息 Map。
     *
     * <p><b>异常/边界</b>：空数组返回空列表；扩展名非法或写盘失败抛 {@code BusinessException}。
     *
     * @param files 前端上传的文件数组，可为 null
     * @return [{name,url,type}] 列表，type 为 image 或 video
     */
    public List<Map<String, String>> saveAll(MultipartFile[] files) {
        List<Map<String, String>> result = new ArrayList<>();
        if (files == null || files.length == 0) {
            return result;
        }

        try {
            Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);

            for (MultipartFile file : files) {
                if (file == null || file.isEmpty()) {
                    continue;
                }
                String ext = extensionOf(file.getOriginalFilename());
                if (!ALLOWED_EXT.contains(ext)) {
                    throw new BusinessException("不支持的附件类型：" + ext);
                }

                String objectName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
                Files.write(dir.resolve(objectName), file.getBytes());

                Map<String, String> item = new HashMap<>();
                item.put("name", file.getOriginalFilename() == null ? objectName : file.getOriginalFilename());
                item.put("url", "/uploads/" + objectName);
                item.put("type", isVideo(ext) ? "video" : "image");
                result.add(item);
            }
        } catch (IOException e) {
            throw new BusinessException("附件保存失败：" + e.getMessage());
        }
        return result;
    }

    /** 取小写扩展名（不含点）；无文件名或无点返回空串 */
    private String extensionOf(String originalFilename) {
        if (originalFilename == null || !originalFilename.contains(".")) {
            return "";
        }
        return originalFilename.substring(originalFilename.lastIndexOf(".") + 1)
                .toLowerCase(Locale.ROOT);
    }

    /** 视频扩展名判定，决定返回 type 是 video 还是 image */
    private boolean isVideo(String ext) {
        return "mp4".equals(ext) || "mov".equals(ext);
    }
}
