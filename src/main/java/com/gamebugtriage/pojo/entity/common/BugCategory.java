package com.gamebugtriage.pojo.entity.common;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Bug 分类实体 —— 对应 MySQL {@code bug_category} 表，是全链路共用的「分类字典」。
 *
 * <p>角色：玩家反馈页用它做自报分类下拉，管理端分类体系页用它做 CRUD，
 * 分诊时 Java 把 active=1 的分类整批塞进 {@code TriageRequest.categories} 交给 Python 进 prompt。
 * 分类定义 / 关键词 / 正反例都参与 LLM 判定，改一次并 bump taxonomy:version，
 * 下次分诊用新定义，历史工单靠自己记录的 taxonomy_version 回放。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>code 全局唯一且不可修改</b>：含 active=0 的停用记录；工单与案例都用 code 引用，
 *       改 code 会让历史数据指向失效分类，所以 update 只 copy 可编辑字段。</li>
 *   <li><b>软删除</b>：删除是把 active 置 0，不物理删除；同 code 再新增时走「恢复」而非 INSERT。</li>
 *   <li><b>OTHER 是兜底分类</b>：不允许停用，否则 LLM 可能给出不存在的 code。</li>
 * </ul>
 */
@Data
public class BugCategory {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 领域：CLIENT / NETWORK / GAMEPLAY / QUEST / PAYMENT / ACCOUNT / UI / SOCIAL / OTHER */
    private String domain;

    /** 稳定编码，如 CLIENT_CRASH；全局唯一（含停用记录），创建后不可改 */
    private String code;

    /** 中文名，如「闪退/崩溃」；修改后历史工单的 ai_category_name 快照不受影响 */
    private String name;

    /** 判定定义，进分诊 prompt，是 LLM 分类的主要依据 */
    private String definition;

    /** 关键词，逗号分隔，进 prompt 辅助判定 */
    private String keywords;

    /** 正例，分号分隔，进 prompt */
    private String positiveExamples;

    /** 易混反例，分号分隔，进 prompt 帮 LLM 区分相似分类 */
    private String negativeExamples;

    /** 展示排序，值越小越靠前 */
    private Integer sortOrder;

    /** 1=启用（玩家可见、进分诊 prompt），0=停用（软删除） */
    private Integer active;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
