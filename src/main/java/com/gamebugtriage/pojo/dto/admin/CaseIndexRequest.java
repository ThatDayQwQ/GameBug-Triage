package com.gamebugtriage.pojo.dto.admin;

import lombok.Data;

/**
 * 案例回流请求 DTO —— Java → Python {@code POST /index/cases} 的入参。
 *
 * <p>字段用驼峰，与 Python {@code api/cases.py} 的 {@code CaseIndexRequest} 一一对应，
 * Jackson 直接序列化，无需转换层。
 *
 * <p><b>关键坑</b>：{@code ticketNo} 会被 Python 拼成 {@code case_id = "ticket_" + ticketNo}，
 * 作为 Milvus 主键（auto_id=False）。所以同一工单多次纠正只会覆盖同一条案例，不会堆重复。
 */
@Data
public class CaseIndexRequest {
    /** 工单号，Python 侧拼成 case_id 作为稳定主键 */
    private String ticketNo;

    /** 工单标题，进案例正文的「症状」段 */
    private String title;

    /** 工单描述原文，进案例正文的「症状」段 */
    private String content;

    /** 平台：Android / iOS / PC，进案例正文的「场景」段 */
    private String platform;

    /** 客户端版本，进案例正文的「场景」段 */
    private String appVersion;

    /** 管理员最终确认的分类 code，作为案例的「最终分类」标签 */
    private String categoryCode;

    /** 玩家自报分类，仅存进 metadata 供参考，不参与判定 */
    private String playerCategoryCode;
}
