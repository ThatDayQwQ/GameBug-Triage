package com.gamebugtriage.mapper.common;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gamebugtriage.pojo.dto.admin.TicketQuery;
import com.gamebugtriage.pojo.entity.common.BugTicket;
import com.gamebugtriage.pojo.vo.admin.AdminStatsVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 工单表 Mapper —— MyBatis-Plus 的 DAO 入口 + 几段原生统计 SQL。
 *
 * <p><b>空接口 ≠ 无 DB 交互</b>：{@code extends BaseMapper<BugTicket>} 让通用 CRUD 的 SQL
 * 由 MyBatis-Plus 运行时生成。本阶段（P1）只建表、暂无读写调用点；
 * P2 玩家提单负责 insert + 回写 AI 字段，P4 管理端负责列表/详情/条件更新确认。
 *
 * <p>设计要点：三个 JSON 字段（attachments / candidates / evidence）在表里是 TEXT，
 * 实体里是 String，不做类型转换器，详情接口用 ObjectMapper 现转。
 *
 * <p><b>为什么这些查询写在 XML 而不是 {@code lambdaQuery()}</b>：
 * 统计是「列 vs 列」比较与聚合（COUNT/AVG），列表查询含 6 个动态条件 + CASE WHEN 排序，
 * MyBatis-Plus 的 LambdaQueryWrapper 只支持「列 vs 值」，写不出来；
 * 硬用 {@code .apply("...")} 拼字符串，字段改名时 IDE 重构不到。
 * SQL 集中在 {@code BugTicketMapper.xml}，一眼看全、有语法高亮，改 SQL 不用重编译 Java。
 *
 * <p><b>全部是只读查询</b>：不写库、不碰 Redis、不调 Python，纯 SELECT。
 */
@Mapper
public interface BugTicketMapper extends BaseMapper<BugTicket> {

    /**
     * 工单列表分页查询（SQL 见同路径下的 BugTicketMapper.xml）。
     *
     * <p><b>关键坑</b>：第一个参数必须是 {@link Page}，MyBatis-Plus 分页插件靠它识别
     * 并自动追加 {@code LIMIT/OFFSET} 与 count 查询；位置错了分页会失效。
     *
     * @param page 分页参数（当前页 / 每页条数），由 Service 构造
     * @param query 六个可选筛选条件，XML 里用 {@code <if>} 动态拼接
     * @return 分页结果（含 total 与当前页记录）
     */
    IPage<BugTicket> selectTicketPage(Page<?> page, @Param("query") TicketQuery query);

    /**
     * 按主键查询工单，并补玩家昵称 / 确认人昵称（SQL 见 XML）。
     *
     * <p>详情的 JSON 字段仍由 Service 解析；这里只负责把展示需要的两个用户名带出来，
     * 避免管理台出现「玩家 #1 / 管理员 #1」这种不友好的占位。
     *
     * @param id 工单主键
     * @return 工单实体（含 playerName / confirmedByName）
     */
    BugTicket selectTicketById(@Param("id") Long id);

    /**
     * 统计四个管理台指标，SQL 见 BugTicketMapper.xml。
     *
     * <p><b>为什么合成一条</b>：4 个指标都基于同一张表，一条 SQL 只扫一次表；
     * 拆成 4 条 {@code count} 要扫 4 次。演示数据量小差别不大，但一条更简洁。
     *
     * <p><b>关键坑</b>（SQL 在 XML 里，这里只记语义）：
     * <ul>
     *   <li><b>采纳率除零</b>：SQL 用 {@code NULLIF} + {@code COALESCE} 兜底为 0；</li>
     *   <li><b>口径一致</b>：采纳率分母与 MTTR 样本都用 {@code status='CONFIRMED'}；</li>
     *   <li><b>MTTR 用 TIMESTAMPDIFF</b>：MySQL 方言，项目全程绑 MySQL，合理；</li>
     *   <li><b>XML 转义</b>：{@code >=} 写成 {@code &gt;=}。</li>
     * </ul>
     *
     * @param pendingStatus 待审状态常量（"PENDING_REVIEW"）
     * @param confirmedStatus 已确认状态常量（"CONFIRMED"）
     * @param todayStart 今日 0 点，由 Java 按 Asia/Shanghai 时区算出后传入
     * @return 四个指标的聚合结果
     */
    AdminStatsVO selectStats(@Param("pendingStatus") String pendingStatus,
                             @Param("confirmedStatus") String confirmedStatus,
                             @Param("todayStart") LocalDateTime todayStart);
}
