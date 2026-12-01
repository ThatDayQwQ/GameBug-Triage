# GameBug-Triage 前端

Vue 3 + Vite + TypeScript + Element Plus + Pinia + Vue Router。

## 启动

```bash
cd frontend
pnpm install
pnpm dev
```

打开 `http://127.0.0.1:5173/`。

开发期 Vite 把 `/user`、`/admin`、`/document`、`/chat`、`/uploads` 代理到 `http://127.0.0.1:8072`，浏览器始终只看到 5173 一个 origin，**后端不需要配 CORS**。

## 页面

| 路由 | 页面 |
|---|---|
| `/#/login` | 玩家登录 |
| `/#/feedback` | 提交 Bug 反馈 |
| `/#/feedback/success` | 提交成功 |
| `/#/admin/login` | 管理员登录 |
| `/#/admin/tickets` | 待审工单 |
| `/#/admin/confirmed` | 已确认工单 |
| `/#/admin/taxonomy` | 分类体系 |
| `/#/admin/documents` | 知识库文档 |
| `/#/admin/assistant` | AI 复审助手 |

## 构建

```bash
pnpm build
```

产物在 `dist/`。生产环境用 Nginx 同源托管 `dist/` 并反代接口，见 `nginx.conf`。

## 约定

- token 分开存：玩家 `gbt_user_token`、管理员 `gbt_admin_token`
- 请求头 `Authorization` 直接放 JWT，不加 `Bearer`
- 业务响应统一判断 `code === 0`
- 提单 / 文档上传是同步长请求，axios 超时分别放宽到 180 秒
- AI 助手 SSE 使用 `fetch + ReadableStream` 读取，不用 `EventSource`
