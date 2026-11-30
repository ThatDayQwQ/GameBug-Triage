package com.gamebugtriage.Controller.admin;

import com.gamebugtriage.Service.common.CategoryService;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.entity.common.BugCategory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端分类体系 CRUD · 转发层 Controller。
 *
 * <p>链路：{@code /admin/categories/**} → {@link #list/create/update/disable}
 * → {@link CategoryService} → MySQL。5 个方法全是薄转发，业务规则在 Service 层。
 * 本 Controller 由 {@code AdminJwtInterceptor} 拦截，只放行 role=ADMIN。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>Bean 名显式指定为 adminCategoryController</b>：玩家端也有一个同名 {@code CategoryController}
 *       （在 Controller/user 包下），Spring 默认按简单类名注册会冲突，必须各自命名；</li>
 *   <li><b>DELETE 是软删除</b>：Service 置 active=0，不物理删除，历史工单引用不丢。</li>
 * </ul>
 */
@RestController("adminCategoryController")
@RequestMapping("/admin/categories")
public class CategoryController {

    /** 分类字典服务：玩家只读与管理端 CRUD 共用 */
    @Autowired
    private CategoryService categoryService;

    /**
     * 列出全部分类（含停用），供管理端分类体系页展示。
     *
     * @return 包装在 {@link Result} 中的全量分类列表
     */
    @GetMapping
    public Result<List<BugCategory>> list() {
        return Result.success(categoryService.listAll());
    }

    /**
     * 新增分类；同 code 的停用记录会被恢复而非重复 INSERT。
     *
     * <p><b>参数来源</b>：请求体 JSON，含 domain/code/name/definition 等字段。
     *
     * @param category 前端提交的分类字段
     * @return 落库后的分类（恢复场景返回原记录）
     */
    @PostMapping
    public Result<BugCategory> create(@RequestBody BugCategory category) {
        return Result.success(categoryService.create(category));
    }

    /**
     * 编辑分类可编辑字段；code 由服务端忽略，不受请求体影响。
     *
     * @param id 分类主键（path 变量）
     * @param category 前端提交的可编辑字段
     * @return 更新后的分类
     */
    @PutMapping("/{id}")
    public Result<BugCategory> update(@PathVariable Long id, @RequestBody BugCategory category) {
        return Result.success(categoryService.update(id, category));
    }

    /**
     * 软删除分类（active=0）；OTHER 兜底分类禁止停用。
     *
     * @param id 分类主键（path 变量）
     * @return 空 {@link Result}
     */
    @DeleteMapping("/{id}")
    public Result<Void> disable(@PathVariable Long id) {
        categoryService.disable(id);
        return Result.success();
    }
}
