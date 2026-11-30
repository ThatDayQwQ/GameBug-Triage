package com.gamebugtriage.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 插件配置 —— 目前只装配分页插件。
 *
 * <p><b>为什么必须显式配</b>：MyBatis-Plus 的分页不是自动生效的。没有这个
 * {@link PaginationInnerInterceptor}，调用 {@code page(...)} 只会把全表查出来再在内存里截断，
 * SQL 里不会出现 {@code LIMIT}，数据量一大就是灾难。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>DbType 必须指定</b>：写死 {@code DbType.MYSQL}，分页方言才对；不指定时插件要自己
 *       探测数据库类型，多一次连接开销。</li>
 *   <li><b>分页插件应放在拦截器链最后</b>：MyBatis-Plus 官方要求「多个功能插件时，分页插件
 *       最后添加」，否则多插件叠加时 SQL 改写顺序会错。当前只有分页一个插件，但保持这个习惯，
 *       以后加乐观锁 / 防全表更新插件时不会踩坑。</li>
 *   <li><b>maxLimit 兜底</b>：设 500，防止前端传 {@code size=999999} 把库拖垮。</li>
 * </ul>
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * 装配 MyBatis-Plus 拦截器链，目前只含分页插件。
     *
     * @return 带分页能力的 {@link MybatisPlusInterceptor}
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        // 单页最大 500 条：防止恶意传超大 size 导致全表扫描
        pagination.setMaxLimit(500L);
        // 请求页码超过总页数时回到首页，而不是返回空列表（前端体验更好）
        pagination.setOverflow(true);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
