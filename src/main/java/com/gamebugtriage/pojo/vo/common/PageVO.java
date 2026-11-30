package com.gamebugtriage.pojo.vo.common;

import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.Data;

import java.util.List;

/**
 * 通用分页响应 VO —— 把 MyBatis-Plus 的 {@link IPage} 转成前端友好的扁平结构。
 *
 * <p><b>为什么不直接返回 {@code IPage}</b>：{@code IPage} 序列化出来字段很多
 * （{@code records/total/size/current/pages/orders/optimizeCountSql/...}），
 * 前端只关心 5 个；且直接暴露 MyBatis-Plus 类型会让前端耦合 ORM 细节。
 *
 * <p>用法：@code PageVO.of(page)}，一行转换。
 */
@Data
public class PageVO<T> {
    /** 当前页数据 */
    private List<T> records;
    /** 总条数 */
    private Long total;
    /** 当前页码（从 1 开始） */
    private Long current;
    /** 每页条数 */
    private Long size;
    /** 总页数 */
    private Long pages;

    /**
     * 把 MyBatis-Plus 分页对象转成前端 VO。
     *
     * @param page MyBatis-Plus 的 {@code page(...)} 返回值
     * @param <T>  记录类型
     * @return 只含 records/total/current/size/pages 的扁平对象
     */
    public static <T> PageVO<T> of(IPage<T> page) {
        PageVO<T> vo = new PageVO<>();
        vo.setRecords(page.getRecords());
        vo.setTotal(page.getTotal());
        vo.setCurrent(page.getCurrent());
        vo.setSize(page.getSize());
        vo.setPages(page.getPages());
        return vo;
    }
}
