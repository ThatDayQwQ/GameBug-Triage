package com.gamebugtriage.Service.common;

import com.gamebugtriage.pojo.entity.common.BugCategory;

import java.util.List;

/**
 * 分类字典服务契约 —— 玩家只读、管理端 CRUD 共用同一个实现。
 *
 * <p>架构位置：Java 业务层，实现在 {@code Service.impl.common.CategoryServiceImpl}。
 * 放 common 包是因为两个角色都用：玩家反馈页读 active=1 的列表，
 * 管理端做增删改，分诊时 Java 也要把 active 分类整批传给 Python。
 *
 * <p>接口方法比 MyBatis-Plus 通用 CRUD 多出来的部分，都是带业务规则的：
 * 软删除、同 code 恢复、code 不可改、版本号递增——详见实现类注释。
 */
public interface CategoryService {
    /** 管理端全量分类（含停用），按 domain + sortOrder 排序 */
    List<BugCategory> listAll();

    /** 玩家端只读：只返回 active=1 的分类，同样排序 */
    List<BugCategory> listActive();

    /** 按主键查分类，查不到抛 BusinessException */
    BugCategory getById(Long id);

    /**
     * 新增分类；若 code 已存在且为停用态，则恢复原记录而非重复 INSERT。
     *
     * @return 落库后的分类（可能是恢复的那条）
     */
    BugCategory create(BugCategory category);

    /** 编辑分类可改字段；code 由服务端忽略，不接受前端覆盖 */
    BugCategory update(Long id, BugCategory category);

    /** 软删除（active=0）；OTHER 兜底分类禁止停用 */
    void disable(Long id);

    /** 校验 code 是否是启用分类，供管理端确认工单时防止写入停用 code */
    boolean isActive(String code);

    /** 读 taxonomy:version，供分诊时随分类一起传给 Python */
    int currentVersion();

    /** taxonomy:version 自增；任何分类写操作后调用 */
    void bumpVersion();
}
