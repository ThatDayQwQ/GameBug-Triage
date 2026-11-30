package com.gamebugtriage;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot 启动入口 —— 本项目「Java 业务/转发层」的进程起点，监听 :8072。
 *
 * <p>架构定位：本项目是双服务结构，本应用负责用户体系、JWT 鉴权、OSS 文件上传、
 * 文档元数据落库，以及把 AI 能力请求转发给 Python :8000；解析分块、向量化、
 * 混合检索与 Agent 流式生成都在 Python 侧。拆成两层是因为 AI 依赖
 * （LangGraph / Milvus / PyTorch 生态）与 Java 业务栈完全不同，独立部署、独立扩容。
 *
 * <p>{@code @SpringBootApplication} 同时开启组件扫描、自动配置与配置属性绑定：
 * 本包下的 Controller / Service / Mapper / Interceptor / Config 都由它扫描进容器，
 * {@code application.yml} 里的 {@code agent.base-url}、{@code aliyun.oss.*}、{@code jwt.secret}
 * 等配置也由此绑定。注意 web 与 webflux 双栈共存——{@code @RestController} 直接返回
 * {@code Flux} 依赖 webflux 的响应式支持。
 *
 * <p>已知坑（与这一层相关）：跨服务的 {@code collectionName} 由前端直传，Java 只校验「是否登录」、
 * 不校验「是否有权访问该集合」，Python :8000 也无鉴权 → 横向越权 P0；详见各 Controller / Service 注释。
 */
@SpringBootApplication
public class GameBugTriageApplication {

    /**
     * 进程主入口：委托 {@link SpringApplication#run} 启动内嵌容器与 Spring 上下文。
     *
     * @param args 命令行参数，可覆盖 {@code application.yml} 中的配置
     */
    public static void main(String[] args) {
        SpringApplication.run(GameBugTriageApplication.class, args);
    }
}
