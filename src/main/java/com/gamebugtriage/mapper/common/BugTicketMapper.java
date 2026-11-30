package com.gamebugtriage.mapper.common;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gamebugtriage.pojo.entity.common.BugTicket;
import org.apache.ibatis.annotations.Mapper;

/**
 * 工单表 Mapper —— MyBatis-Plus 的 DAO 入口，玩家提单与管理端确认共用。
 *
 * <p><b>空接口 ≠ 无 DB 交互</b>：{@code extends BaseMapper<BugTicket>} 让通用 CRUD 的 SQL
 * 由 MyBatis-Plus 运行时生成。本阶段（P1）只建表、暂无读写调用点；
 * P2 玩家提单负责 insert + 回写 AI 字段，P4 管理端负责列表/详情/条件更新确认。
 *
 * <p>设计要点：三个 JSON 字段（attachments / candidates / evidence）在表里是 TEXT，
 * 实体里是 String，不做类型转换器，详情接口用 ObjectMapper 现转。
 */
@Mapper
public interface BugTicketMapper extends BaseMapper<BugTicket> {
}
