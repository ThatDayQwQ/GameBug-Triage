package com.gamebugtriage.pojo.entity.common;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Bug 工单实体 —— 对应 MySQL {@code bug_ticket} 表，是整个分诊闭环的核心数据。
 *
 * <p>状态机：{@code PENDING}（已落库待分诊）→ {@code PENDING_REVIEW}（AI 建议就绪或已降级，待人工）
 * → {@code CONFIRMED}（管理员已确认）。AI 失败不新增状态，照样进 PENDING_REVIEW 并标 RED/HIGH。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>AI 字段全部可空</b>：Python 挂了 / LLM 超时会降级，{@code ai_*} 留空，
 *       管理台要能处理「没有 AI 建议」的工单。</li>
 *   <li><b>ai_category_name / taxonomy_version 是快照</b>：分类后来改名或改定义，
 *       历史工单仍保留当时的值，保证可回放。</li>
 *   <li><b>三个 JSON 字段用 String 存</b>：详情接口用 ObjectMapper 转成数组，
 *       不引 MyBatis-Plus 的 JacksonTypeHandler，保持 SQL 直观（共 3 处，够用）。</li>
 * </ul>
 */
@Data
public class BugTicket {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 工单号，前端可见，格式 TyyyyMMddNNNN；由 Redis INCR 生成，避免并发重复 */
    private String ticketNo;

    /** 玩家 id，取自 JWT claims，不接受前端指定 */
    private Integer userId;

    private String title;

    private String content;

    /** Android / iOS / PC */
    private String platform;

    /** 客户端版本，如 1.8.3 */
    private String appVersion;

    /** 玩家自报分类 code，仅作参考，不参与最终判定 */
    private String playerCategoryCode;

    /** 附件列表 JSON：[{"name","url","type"}]，存本地 /uploads 相对路径 */
    private String attachmentsJson;

    /** AI 建议分类 code；降级时为空 */
    private String aiCategoryCode;

    /** AI 建议分类名快照，分类后来改名不影响历史工单展示 */
    private String aiCategoryName;

    /** 置信度 0~1，DECIMAL(5,4)，Java 侧用 BigDecimal 避免浮点误差 */
    private BigDecimal aiConfidence;

    /** 分诊时使用的分类体系版本，便于回放「当时用的哪版定义」 */
    private Integer taxonomyVersion;

    /** 给管理员看的判定解释 */
    private String aiReason;

    /** Top-3 候选及分数 JSON */
    private String candidatesJson;

    /** 相似案例证据 JSON */
    private String evidenceJson;

    /** 0=正常，1=降级（rerank/LLM/Milvus 任一环节失败） */
    private Integer degraded;

    /** PENDING / PENDING_REVIEW / CONFIRMED */
    private String status;

    /** HIGH / NORMAL / LOW，只决定队列排序，不决定自动通过 */
    private String reviewPriority;

    /** 管理员最终确认的分类 code */
    private String finalCategoryCode;

    /** 确认人 admin.id */
    private Long confirmedBy;

    /** 确认时间，已确认列表展示用 */
    private LocalDateTime confirmedAt;

    /** 管理员备注 */
    private String adminNote;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** 非表字段：列表/详情联查 user.username，仅用于管理台展示 */
    @TableField(exist = false)
    private String playerName;

    /** 非表字段：详情联查 admin.username，仅用于已确认工单展示 */
    @TableField(exist = false)
    private String confirmedByName;
}
