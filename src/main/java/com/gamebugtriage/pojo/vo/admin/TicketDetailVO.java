package com.gamebugtriage.pojo.vo.admin;

import com.gamebugtriage.pojo.entity.common.BugTicket;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 工单详情 VO —— {@code GET /admin/tickets/{id}} 的返回体。
 *
 * <p><b>为什么需要它</b>：{@code bug_ticket} 里三个字段是 JSON 字符串
 * （{@code attachments_json / candidates_json / evidence_json}），前端拿到字符串没法直接渲染，
 * 需要在这里解析成数组。
 *
 * <p><b>为什么不用 MyBatis-Plus 的 {@code JacksonTypeHandler}</b>：只有 3 个字段需要转换，
 * 用 {@code ObjectMapper.readValue} 两行就够；保持实体字段为 {@code String} 让 SQL 最直观，
 * 也避免给实体引入 ORM 之外的类型转换配置。
 *
 * <p>三个数组元素类型直接做成静态内部类，不再单独建文件——它们只在详情响应里出现。
 */
@Data
public class TicketDetailVO {
    /** 工单原始实体，含全部标量字段（AI 结论、状态、确认信息等） */
    private BugTicket ticket;

    /** 玩家上传的附件（解析自 attachments_json） */
    private List<Attachment> attachments;

    /** AI 给出的 Top-3 候选分类（解析自 candidates_json） */
    private List<Candidate> candidates;

    /** AI 引用的相似案例证据（解析自 evidence_json） */
    private List<Evidence> evidence;

    /** 附件元素：name 原始文件名、url 可访问地址、type=image/video */
    @Data
    public static class Attachment {
        private String name;
        private String url;
        private String type;
    }

    /** 候选分类元素：code 分类编码、score 该分类的得分（0~1） */
    @Data
    public static class Candidate {
        private String code;
        private BigDecimal score;
    }

    /** 证据元素：caseId 案例主键、snippet 案例摘要、similarity 相似度（0~1） */
    @Data
    public static class Evidence {
        private String caseId;
        private String snippet;
        private BigDecimal similarity;
    }
}
