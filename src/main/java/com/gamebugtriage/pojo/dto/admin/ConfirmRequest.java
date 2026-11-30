package com.gamebugtriage.pojo.dto.admin;

import lombok.Data;

/**
 * 工单确认请求体 —— {@code POST /admin/tickets/{id}/confirm} 的 JSON body。
 *
 * <p><b>关键行为</b>：{@code categoryCode} 必填，由 Service 校验「分类存在且启用」；
 * {@code note} 选填，管理员快速确认时不必写备注。
 *
 * <p><b>关键坑</b>：确认人 {@code adminId} 不在本 DTO 里——由 Controller 从 JWT claims 取，
 * 前端伪造不了。若放进 DTO，前端可以冒充任意管理员确认工单。
 */
@Data
public class ConfirmRequest {
    /** 管理员最终确认的分类 code，必填；Service 会校验其存在且 active=1 */
    private String categoryCode;

    /** 管理员备注，选填；最长 500 字（对应 bug_ticket.admin_note 字段长度） */
    private String note;
}
