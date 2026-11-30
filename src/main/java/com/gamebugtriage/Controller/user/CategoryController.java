package com.gamebugtriage.Controller.user;

import com.gamebugtriage.Service.common.CategoryService;
import com.gamebugtriage.pojo.Result;
import com.gamebugtriage.pojo.entity.common.BugCategory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 玩家端只读分类入口 · 转发层 Controller。
 *
 * <p>链路：{@code GET /user/categories} → {@link #list()} → {@link CategoryService#listActive()}
 * → MySQL（只查 active=1）。玩家反馈页用它渲染自报分类下拉框，
 * 与管理端 {@code /admin/categories} 共用同一个 Service，但只暴露读能力。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>不能返回停用分类</b>：玩家表单只能选 active=1 的，Service 层已过滤；</li>
 *   <li><b>Bean 名显式指定为 userCategoryController</b>：管理端有同名类，避免 Spring 注册冲突。</li>
 * </ul>
 */
@RestController("userCategoryController")
@RequestMapping("/user/categories")
public class CategoryController {

    /** 分类字典服务：这里只调它的 listActive() 只读方法 */
    @Autowired
    private CategoryService categoryService;

    /**
     * 列出启用分类，供玩家反馈表单使用。
     *
     * <p><b>关键行为</b>：整段转发给 {@link CategoryService#listActive()}，按 domain + sortOrder 排序；
     * 前端按 domain 分组展示，不暴露管理端编辑能力。
     *
     * @return 包装在 {@link Result} 中的启用分类列表
     */
    @GetMapping
    public Result<List<BugCategory>> list() {
        return Result.success(categoryService.listActive());
    }
}
