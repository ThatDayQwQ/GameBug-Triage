package com.gamebugtriage.pojo.dto.common;

import lombok.Data;

import java.util.List;

/**
 * 分诊请求 DTO —— Java → Python {@code POST /triage} 的入参，字段驼峰与 Python Pydantic 对齐。
 *
 * <p>分类数据由 Java 每次从 MySQL 查 active=1 的分类整批塞进来，Python 不直连 MySQL；
 * taxonomyVersion 用来标记「这次用的是哪版分类定义」，便于回放。
 *
 * <p><b>关键坑</b>：跨服务传 DTO 而非 Map.of——Map.of 遇 null 直接 NPE（老代码踩过），
 * DTO 字段可为 null 且序列化稳定。
 */
@Data
public class TriageRequest {
    private String ticketNo;
    private String title;
    private String content;
    private String platform;
    private String appVersion;
    private String playerCategoryCode;
    private Integer taxonomyVersion;
    /** 全量启用分类卡，26 个叶子 + OTHER */
    private List<CategoryCard> categories;

    /** 单张分类卡：code/name/定义/关键词/正反例，全部进 prompt */
    @Data
    public static class CategoryCard {
        private String code;
        private String name;
        private String definition;
        private String keywords;
        private String positiveExamples;
        private String negativeExamples;
    }
}
