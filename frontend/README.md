# 前端（M1）

Vue 3 + Vite + TypeScript 单页应用，覆盖 M1 已落地的后端能力：登录与会话、项目与进度、合同与变更、往来单位、附件、用户与角色、数据字典。

## Docker（默认开发方式）

根目录的 Docker Compose 会启动 Vite dev server 容器，源码目录 bind mount，支持热更新：

```powershell
.\scripts\start.ps1
```

前端容器监听 8089，`/api` 代理到 `http://backend:10080`；Docker Desktop 下启用轮询。修改 `package.json` / `package-lock.json` 后需要 `.\scripts\start.ps1 -ForceBuild`。

## 本机开发（只调前端时可用）

```bash
cd frontend
npm install
npm run dev        # http://localhost:8089
```

开发服务器把 `/api` 代理到后端，默认 `http://localhost:10080`。后端不在默认端口时：

```powershell
$env:VITE_PROXY_TARGET = "http://127.0.0.1:10080"
npm run dev
```

生产构建：

```bash
npm run build      # 先 vue-tsc 类型检查，再输出 dist/
npm run preview    # http://localhost:8089
```

部署时把 `dist/` 交给网关/静态服务器，并把 `/api` 反向代理到后端；Session Cookie 与 CSRF 均为同源，不需要额外 CORS 配置。

## 页面

| 路由 | 页面 | 权限 |
|---|---|---|
| `/login` | 登录 | 匿名 |
| `/change-password` | 强制/主动改密 | 登录 |
| `/dashboard` | 经营驾驶舱（月度实际回款/付款、计划回款、下钻、承揽合同执行表） | `dashboard.view` |
| `/projects`、`/projects/:id` | 项目列表、详情（基本信息 / 成员关系 / 进度 / 关联合同 / 文件） | `project.view` |
| `/contracts`、`/contracts/:id` | 合同列表、详情（基本信息 / 项目分配 / 关联合同 / 变更审批 / 执行情况 / 履约节点 / 收付款 / 文件） | `contract.view` |
| `/relations` | 合同关联图谱（承揽/外委，筛选、聚焦、节点/边抽屉） | `contract.view` + `contract.graph` |
| `/system/users` | 用户管理、重置密码、强制下线、会话查看 | `system.user` |
| `/system/roles` | 角色权限矩阵 | `system.user` |
| `/system/counterparties` | 往来单位 | `contract.view` |
| `/system/dictionaries` | 数据字典与编号规则（只读） | 登录 |

导航按权限码过滤；写按钮按 `project.create/update`、`contract.create/update/change`、`approve.contract_change`、`system.user` 等权限隐藏。数据范围由后端 `ScopeContext` 决定，越权对象在页面上表现为 404。

## 交互约定

- 登录前先取 `GET /api/auth/csrf`，写请求自动带 `X-XSRF-TOKEN`；Session Cookie 由浏览器同源携带。
- `401` 自动清理本地用户状态并跳转登录；`403 PASSWORD_CHANGE_REQUIRED` 由路由守卫转到改密页。
- 合同变更审核人不能是提交人：提交人看不到「通过」按钮，后端仍会二次校验。
- 附件上传使用内容哈希去重；同一项目重复文件返回已有记录。
- 列表筛选写入 URL 查询参数，详情页签使用 `?tab=`，刷新与返回可恢复。

## 已实现范围与后续

已实现：驾驶舱收入支出（资金口径、月度实际回款/付款、计划回款、下月计划、下钻、承揽合同执行表）；合同执行情况（计划/实际回款、计划/实际外委付款）；履约节点维护与按月生成；收付款登记、编辑、作废与红冲；外委合同显示累计已付/有效金额/剩余可付，超限由后端阻断。图表使用 ECharts 按需引入（独立 chunk）。

后续：结算记录、收入确认与成本页面、导入中心、研发/资产/经营分析完整页面；驾驶舱的风险卡与年度目标对照尚未接入。
