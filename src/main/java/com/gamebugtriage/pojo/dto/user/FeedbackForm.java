package com.gamebugtriage.pojo.dto.user;

import lombok.Data;
import org.springframework.web.multipart.MultipartFile;

/**
 * 玩家反馈表单 DTO —— {@code POST /user/feedback} 的 multipart 入参。
 *
 * <p>用 {@code @ModelAttribute} 绑定：文本字段按名字自动映射，文件数组绑到 attachments。
 * userId 不在本对象里——由 Controller 从 JWT claims 取，前端伪造不了。
 *
 * <p><b>关键坑</b>：本类不加 {@code @Validated}/{@code @NotNull} 等校验注解，
 * 必填校验在 Service 层手写（全局异常处理器会把校验异常吞成 code:1，
 * 手写能给出更明确的中文提示）。
 */
@Data
public class FeedbackForm {
    /** 反馈标题 */
    private String title;

    /** 问题描述原文 */
    private String content;

    /** 平台：Android / iOS / PC */
    private String platform;

    /** 客户端版本，如 1.8.3 */
    private String appVersion;

    /** 玩家自报分类 code，仅参考，不参与最终判定 */
    private String playerCategoryCode;

    /** 附件文件数组（截图/视频，最多 9 个），由 FileStorageUtil 写本地 */
    private MultipartFile[] attachments;
}
