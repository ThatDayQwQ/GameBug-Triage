package com.gamebugtriage.config;

import com.gamebugtriage.interceptors.admin.AdminJwtInterceptor;
import com.gamebugtriage.interceptors.user.UserJwtInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

/**
 * Web 层配置：注册玩家/管理员两个 JWT 拦截器 + 玩家附件静态资源映射。
 *
 * <p>玩家拦截器只拦 {@code /user/**}，管理员拦截器拦
 * {@code /admin/**}、{@code /document/**}、{@code /chat/**}；
 * 登录接口各自放行（登录本身就是要拿 token），避免登录请求被要求带 token。
 *
 * <p><b>关键坑</b>：
 * <ul>
 *   <li><b>玩家拦截器必须加 {@code @Qualifier}</b>：{@code AdminJwtInterceptor} 继承
 *       {@code UserJwtInterceptor}，按父类型注入时容器里有两个候选 Bean，
 *       不指定名字会抛 {@code NoUniqueBeanDefinitionException}；
 *       管理员拦截器按子类型注入只有一个候选，无需 Qualifier。</li>
 *   <li><b>放行清单要覆盖两个登录口</b>：{@code /user/login} 与 {@code /admin/login} 都不带 token，
 *       漏放行会导致谁都登不进去。</li>
 *   <li><b>{@code /uploads/**} 不在任何拦截器路径内</b>：附件用 {@code <img>}/{@code <video>}
 *       标签直接加载，不会带 Authorization 头，所以天然放行；不要把它加进拦截路径。</li>
 * </ul>
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** 玩家登录拦截器：按父类型注入，因子类也匹配故必须用 Qualifier 指定 */
    @Autowired
    @Qualifier("userJwtInterceptor")
    private UserJwtInterceptor userJwtInterceptor;

    /** 管理员拦截器：按子类型注入，容器里只有一个候选，无需 Qualifier */
    @Autowired
    private AdminJwtInterceptor adminJwtInterceptor;

    /** 玩家反馈附件目录，对应 application.yml 的 app.upload-dir */
    @Value("${app.upload-dir:./uploads}")
    private String uploadDir;

    /**
     * 注册两个拦截器并各自配置拦截/放行路径。
     *
     * <p><b>关键行为</b>：玩家拦 {@code /user/**} 放行登录注册；
     * 管理员拦 {@code /admin/**}、{@code /document/**}、{@code /chat/**} 放行登录。
     * 两个拦截器职责单一，不在一个拦截器里用 if 分支判断角色。
     *
     * @param registry Spring MVC 的拦截器注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(userJwtInterceptor)
                .addPathPatterns("/user/**")
                .excludePathPatterns("/user/login", "/user/register");

        registry.addInterceptor(adminJwtInterceptor)
                .addPathPatterns("/admin/**", "/document/**", "/chat/**")
                .excludePathPatterns("/admin/login");
    }

    /**
     * 把本地附件目录映射成静态资源 {@code /uploads/**}。
     *
     * <p><b>关键行为</b>：用 {@code toUri()} 生成 file:// 前缀，避免 Windows 下手拼
     * {@code file:C:\...} 的路径坑；路径不存在时 Spring 启动时自动按目录创建由 FileStorageUtil 负责。
     *
     * <p><b>权限</b>：{@code /uploads/**} 不在任何拦截器路径内，浏览器可直接访问，
     * 与「附件是工单证据、知道 URL 即可看」的演示级定位一致。
     *
     * @param registry Spring MVC 的静态资源注册表
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(uploadDir).toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(location);
    }
}
