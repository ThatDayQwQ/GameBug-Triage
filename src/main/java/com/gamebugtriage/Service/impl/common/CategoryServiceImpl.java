package com.gamebugtriage.Service.impl.common;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gamebugtriage.Service.common.CategoryService;
import com.gamebugtriage.mapper.common.BugCategoryMapper;
import com.gamebugtriage.pojo.entity.common.BugCategory;
import com.gamebugtriage.utils.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;

/**
 * 分类字典实现 —— P1 里唯一有业务规则的服务，其余 CRUD 都能直接用 MyBatis-Plus。
 *
 * <p>链路：玩家 / 管理端 Controller → {@link CategoryService} → 本类 → {@code BugCategoryMapper}
 * → MySQL {@code bug_category}；分类写操作额外写 Redis 的 {@code taxonomy:version}。
 *
 * <p><b>为什么有些方法不直接用 MyBatis-Plus 的通用 CRUD</b>：
 * <ul>
 *   <li><b>create 不能直接 save</b>：code 有唯一索引，停用后同 code 再建会冲突 → 走「恢复」；</li>
 *   <li><b>update 不能直接 updateById(前端对象)</b>：code 不可改，只 copy 可编辑字段，
 *       防前端篡改 code 破坏历史工单引用；</li>
 *   <li><b>disable 不能 removeById</b>：软删除保住历史引用，且 OTHER 禁止停用。</li>
 * </ul>
 * 查询类（listAll / listActive / isActive / getById）则直接用 {@code lambdaQuery()}，
 * 这正是「最简单 CRUD」与「稍复杂 CRUD」的分界。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>code 全局唯一（含停用）</b>：查重不区分 active，否则会插出两条同 code；</li>
 *   <li><b>每次写操作都要 bumpVersion</b>：分诊 prompt 用新定义，历史工单靠 taxonomy_version 回放；</li>
 *   <li><b>code 规范化为大写</b>：存库与查重统一 trim + toUpperCase，避免大小写重复。</li>
 * </ul>
 */
@Service
public class CategoryServiceImpl extends ServiceImpl<BugCategoryMapper, BugCategory> implements CategoryService {

    /** 分类体系版本号 Redis key：任何分类写操作都 INCR 它 */
    private static final String VERSION_KEY = "taxonomy:version";

    /** Redis 操作：读写 taxonomy:version */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 管理端全量分类，按 domain + sortOrder 排序。
     *
     * <p><b>关键行为</b>：{@code lambdaQuery()} 不带 where 条件，含 active=0 的停用记录；
     * 前端分类体系页据此展示并标记「已停用」。
     *
     * @return 全部分类，含停用
     */
    @Override
    public List<BugCategory> listAll() {
        return lambdaQuery()
                .orderByAsc(BugCategory::getDomain)
                .orderByAsc(BugCategory::getSortOrder)
                .list();
    }

    /**
     * 玩家端只读分类：只取 active=1。
     *
     * <p><b>关键行为</b>：加 {@code eq(active,1)} 过滤，停用的分类不会出现在反馈表单里；
     * 排序与全量一致，前端按 domain 分组展示。
     *
     * @return 启用分类列表
     */
    @Override
    public List<BugCategory> listActive() {
        return lambdaQuery()
                .eq(BugCategory::getActive, 1)
                .orderByAsc(BugCategory::getDomain)
                .orderByAsc(BugCategory::getSortOrder)
                .list();
    }

    /**
     * 按主键查分类，查不到抛业务异常。
     *
     * <p><b>参数来源</b>：管理端 PUT / DELETE 的 path 变量 id。
     *
     * <p><b>异常/边界</b>：null 时抛 {@code BusinessException("分类不存在")}，
     * 由全局异常处理器转成 HTTP 200 + code:1。
     *
     * @param id 分类主键
     * @return 分类实体
     */
    @Override
    public BugCategory getById(Long id) {
        BugCategory category = baseMapper.selectById(id);
        if (category == null) {
            throw new BusinessException("分类不存在");
        }
        return category;
    }

    /**
     * 新增分类；同 code 的停用记录走「恢复」而非重复 INSERT。
     *
     * <p><b>参数来源</b>：管理端 POST /admin/categories 的请求体。
     *
     * <p><b>关键行为</b>：
     * <ol>
     *   <li>validate 校验 code/name/domain 非空；code 规范化为大写；</li>
     *   <li>按 code 查重（不区分 active）：已启用 → 拒绝；已停用 → 覆盖可编辑字段并 active=1；</li>
     *   <li>全新 code → 设 active=1、sortOrder 默认 0 后 insert；</li>
     *   <li>最后 bumpVersion。</li>
     * </ol>
     *
     * <p><b>异常/边界</b>：code 已启用 / 必填为空 → {@code BusinessException}；
     * 并发创建同 code 时数据库唯一索引会抛 {@code DuplicateKeyException}，
     * 这里捕获后重新查询并按「已存在」规则处理，不把原始 SQL 异常抛给前端。
     *
     * @param category 前端提交的分类字段
     * @return 落库后的分类（恢复场景返回原记录，id 不变）
     */
    @Override
    public BugCategory create(BugCategory category) {
        validate(category);
        String code = normalizeCode(category.getCode());
        category.setCode(code);

        // 查重不区分 active：code 全局唯一（含停用记录）
        BugCategory existing = lambdaQuery()
                .eq(BugCategory::getCode, code)
                .one();
        if (existing != null) {
            return restoreOrReject(existing, category);
        }

        category.setActive(1);
        if (category.getSortOrder() == null) {
            category.setSortOrder(0);
        }
        try {
            baseMapper.insert(category);
        } catch (DuplicateKeyException e) {
            // 并发窗口：两个请求同时走到这里，都查到 code 不存在，其中一个先 INSERT 成功。
            // 后到的那个会撞唯一索引——重新查一次，按「已存在」规则处理：
            // 已启用则提示重复，已停用则恢复；不能把 DuplicateKeyException 原样抛给前端。
            BugCategory concurrent = lambdaQuery()
                    .eq(BugCategory::getCode, code)
                    .one();
            if (concurrent != null) {
                return restoreOrReject(concurrent, category);
            }
            // 理论上不该到这里（除非刚插入又被删），给出可重试的提示
            throw new BusinessException("分类创建失败，请重试");
        }
        bumpVersion();
        return category;
    }

    /**
     * 处理「同 code 已存在」：已启用 → 拒绝；已停用 → 恢复原记录。
     *
     * <p>抽成独立方法是因为正常查重路径与并发 DuplicateKey 路径都要用同一套规则，
     * 避免两处逻辑写歪。
     *
     * @param existing 数据库中已存在的分类
     * @param incoming 本次请求提交的分类字段
     * @return 恢复后的分类（id 不变）
     */
    private BugCategory restoreOrReject(BugCategory existing, BugCategory incoming) {
        if (Integer.valueOf(1).equals(existing.getActive())) {
            throw new BusinessException("分类编码已存在");
        }
        // code 已存在但已停用：恢复原记录，避免重复 INSERT 触发唯一键冲突
        copyEditableFields(existing, incoming);
        existing.setActive(1);
        baseMapper.updateById(existing);
        bumpVersion();
        return existing;
    }

    /**
     * 编辑分类可改字段；code 不接受前端覆盖。
     *
     * <p><b>关键行为</b>：先 getById 拿库里的原记录，只 copy 可编辑字段过去，
     * code 保持库里的值不变——防止前端篡改 code 让历史工单引用失效。
     * 最后 bumpVersion。
     *
     * <p><b>异常/边界</b>：id 不存在抛「分类不存在」。
     *
     * @param id 分类主键
     * @param category 前端提交的可编辑字段
     * @return 更新后的分类
     */
    @Override
    public BugCategory update(Long id, BugCategory category) {
        BugCategory existing = getById(id);
        // code 不允许修改；只覆盖可编辑字段
        copyEditableFields(existing, category);
        baseMapper.updateById(existing);
        bumpVersion();
        return existing;
    }

    /**
     * 软删除分类（active=0）；OTHER 兜底分类禁止停用。
     *
     * <p><b>为什么不用 removeById</b>：工单与案例都用 code 引用分类，物理删除会让历史数据
     * 失去分类名；软删除后玩家端看不到，管理端和历史工单仍能看到原分类。
     *
     * <p><b>异常/边界</b>：OTHER 抛「OTHER 是兜底分类，不能停用」——LLM 需要一个稳住的兜底 code。
     *
     * @param id 分类主键
     */
    @Override
    public void disable(Long id) {
        BugCategory category = getById(id);
        if ("OTHER".equals(category.getCode())) {
            throw new BusinessException("OTHER 是兜底分类，不能停用");
        }
        category.setActive(0);
        baseMapper.updateById(category);
        bumpVersion();
    }

    /**
     * 校验 code 是否是启用分类，供管理端确认工单时防写入停用 code。
     *
     * <p><b>关键行为</b>：code 先规范化为大写，再按 code + active=1 计数。
     * 空 code 直接返回 false，不走 SQL。
     *
     * @param code 分类编码
     * @return 存在且启用返回 true
     */
    @Override
    public boolean isActive(String code) {
        if (!StringUtils.hasText(code)) {
            return false;
        }
        return lambdaQuery()
                .eq(BugCategory::getCode, normalizeCode(code))
                .eq(BugCategory::getActive, 1)
                .count() > 0;
    }

    /**
     * 读 taxonomy:version；Redis 无值或非法值时回落 1。
     *
     * <p>分诊时随分类一起传给 Python，工单也存一份快照，便于回放。
     *
     * @return 当前版本号
     */
    @Override
    public int currentVersion() {
        String value = stringRedisTemplate.opsForValue().get(VERSION_KEY);
        if (!StringUtils.hasText(value)) {
            return 1;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /**
     * taxonomy:version 自增；create / update / disable 成功后调用。
     *
     * <p>下次分诊的 prompt 用新定义；历史工单记录的 taxonomy_version 不变，保证可回放。
     */
    @Override
    public void bumpVersion() {
        stringRedisTemplate.opsForValue().increment(VERSION_KEY);
    }

    /** 必填校验：code / name / domain 都不能为空，字段级错误直接抛业务异常 */
    private void validate(BugCategory category) {
        if (category == null || !StringUtils.hasText(category.getCode())) {
            throw new BusinessException("分类 code 不能为空");
        }
        if (!StringUtils.hasText(category.getName())) {
            throw new BusinessException("分类名称不能为空");
        }
        if (!StringUtils.hasText(category.getDomain())) {
            throw new BusinessException("分类领域不能为空");
        }
    }

    /** code 统一 trim + 大写，避免 CLIENT_CRASH 与 client_crash 被当成两个分类 */
    private String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    /** 只 copy 可编辑字段，code / active / 时间戳都不动（name/定义/关键词/正反例/排序） */
    private void copyEditableFields(BugCategory target, BugCategory source) {
        target.setDomain(source.getDomain());
        target.setName(source.getName());
        target.setDefinition(source.getDefinition());
        target.setKeywords(source.getKeywords());
        target.setPositiveExamples(source.getPositiveExamples());
        target.setNegativeExamples(source.getNegativeExamples());
        target.setSortOrder(source.getSortOrder() == null ? 0 : source.getSortOrder());
    }
}
