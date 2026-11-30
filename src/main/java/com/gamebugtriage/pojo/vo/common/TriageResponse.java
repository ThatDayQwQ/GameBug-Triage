package com.gamebugtriage.pojo.vo.common;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 分诊响应 VO —— Python {@code POST /triage} 的出参，也是 Java 回写 bug_ticket 的 AI 字段来源。
 *
 * <p>字段驼峰与 Python 对齐：Python 返回 categoryCode/confidence/candidates/evidence 等，
 * Jackson 直接反序列化到本类。
 *
 * <p><b>关键坑</b>：confidence/score/similarity 用 BigDecimal 而非 Double，
 * 避免 0.9200000001 这类浮点误差——数据库 ai_confidence 是 DECIMAL(5,4)。
 */
@Data
public class TriageResponse {
    /** AI 建议分类 code，保证在请求的分类白名单内 */
    private String categoryCode;
    /** 分类名快照 */
    private String categoryName;
    /** 置信度 0~1 */
    private BigDecimal confidence;
    /** HIGH / NORMAL / LOW，只决定队列排序 */
    private String priority;
    /** 给管理员看的判定解释 */
    private String reason;
    /** Top-3 候选及分数 */
    private List<Candidate> candidates;
    /** 相似案例证据 */
    private List<Evidence> evidence;
    /** 是否降级（rerank/LLM/检索任一环节失败） */
    private Boolean degraded;

    @Data
    public static class Candidate {
        private String code;
        private BigDecimal score;
    }

    @Data
    public static class Evidence {
        private String caseId;
        private String snippet;
        private BigDecimal similarity;
    }
}
