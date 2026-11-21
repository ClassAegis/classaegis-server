# 终端策略与校内运维页面验收（27—32）

本批范围是前端页面、设置校验与可操作会话演示。没有新增真实终端执行能力。仅 `demo=1` 且具有管理权限时允许模拟写入；刷新重置，跨页保留。软件、网址测试统计均来自手动测试，不冒充设备拦截统计。Linux／Windows 平台分布、容量与边缘节点均明确标记为样例。

## 页面入口

| 编号 | 演示入口 | 可操作内容 |
|---|---|---|
| 27 | `?demo=1#apps-policy` | 软件黑／白名单、进程通配符、教学白名单、Windows 窗口进程／标题／类名 AND 规则、关闭／隐藏动作、启停、平台、设备、有效日期／星期／时段、匹配沙箱、测试统计及模拟下发记录 |
| 28 | `?demo=1#web-policy` | 域名规范化、子域名选项、黑／白名单、教学域名优先、完整 URL 匹配测试、只保留域名的脱敏测试历史、逐设备模拟结果 |
| 29 | `?demo=1#cleanup` | 清理／迁移规则、平台目录、文件年龄与大小阈值、虚拟扫描、保护文件不可选、逐文件确认、预览过期／策略变更要求重扫、空间检查、逐文件新旧路径历史 |
| 30 | `?demo=1#restore` | UWF／第三方／Overlay 方案草稿、平台兼容校验、保护卷、排除目录、恢复方式、维护窗口、升级穿透草稿；在线预检查始终显示待接入，不执行冻结或重启 |
| 31 | `?demo=1#ai-risk` | 本地识别参数草稿、设备与分类、示例置信阈值、采样间隔、留档期、提醒筛选与分类统计、预置情景回放、确认／误报／忽略、必填说明、复核留痕、带水印示意 SVG |
| 32 | `?demo=1#storage` | 分类容量、边缘状态、容量告警阈值、备份计划与保留策略草稿、演示清单生成／真实 SHA-256 校验／JSON 导入导出、保留期预览、恢复前检查及 JSON 报告导出 |

真实模式下 `#storage` 继续由原有 `StoragePage.vue` 调用真实备份接口，并保持 ADMIN 访问限制。其他新页面不生成样例业务记录、不能保存／下发。概览的规则设置跳转新策略页，原图表及快速开关仍为已有独立概览演示，不代表新策略已投递到设备。

## 实际命令

工作目录：`E:\ClassAegis\classaegis-server\web`。

```powershell
node -e "import('./src/utils/terminal-workspace.js').then(m=>console.log(Object.keys(m)))"
npm.cmd test 2>&1 | Tee-Object -FilePath docs/terminal-pages-tests-2026-11-15.log
npm.cmd run build 2>&1 | Tee-Object -FilePath docs/terminal-pages-build-2026-11-15.log
git diff --check
npm.cmd run dev -- --host 127.0.0.1 --port 1423 --strictPort
```

- Node 模块载入成功。全部 85 项测试通过，其中本轮新增 19 项。测试覆盖会话隔离、系统／教学优先、平台大小写、窗口 AND 匹配、域名边界、脱敏记录、无效设备、平台与离线跳过、路径保护、虚拟清理与迁移原子空间检查、过期／状态变化重扫、还原方案兼容、风险终态、SVG XML 转义、清单版本／结构／篡改、最后已校验清单保留、恢复前提。
- Vite 构建成功。仍有超过 500 kB 的分包提示，主要是现有主包与 ExcelJS；本轮新页面按需载入，没有增加依赖。
- 开发预览运行在 `http://127.0.0.1:1423/`。浏览器实际点验均在 `?demo=1` 内，未操作真实设备与真实备份。

## 浏览器实际点验

1. 软件页编辑并保存；切换设备与时段页签，设备显示样例平台；空名称保存被拒绝。模拟下发给前四台示例设备，结果为两台模拟接收、一台平台不符、一台离线跳过。匹配 `game.exe` 得到 `BLOCK`，跨页返回记录仍在。
2. 网址页编辑并保存；`https://games.example/play` 命中限制；`https://basic.smartedu.cn/lesson?student=demo` 命中教学放行；历史仅保留域名。
3. 清理预览包含两份保护审计日志，其复选框禁用。全选仅选中四份可操作条目，确认后生成共 144 MiB 的虚拟清理结果。更改为下载目录迁移，全选共 6.70 GiB 时提示空间不足且保留预览；改选两份 360 MiB 视频，生成合计 720 MiB 的逐文件新旧路径记录。
4. 还原页查看并保存草稿；预检查在线目标显示“方案待接入 · 不可执行还原”，其他目标显示离线／平台不符。
5. 风险页空说明复核被拒绝；填写说明后标记误报，展示复核人、时间和说明，状态不再提供修改入口。启用演示草稿后手动回放预置情景生成待复核记录，明确标记未运行模型。
6. 存储页查看分类容量、样例边缘节点；生成清单、校验摘要、真实下载 JSON。将同一下载文件通过文件选择器重新载入，页面显示 SHA-256 匹配；保留期预览保护最后一份已校验清单。恢复前演练未勾选前提时拒绝，确认空库和密钥独立保管后生成 `CHECKLIST_ONLY` 报告。存储设置可保存。
7. 390×844 下检查六个页面的 DOM 宽度及软件策略编辑弹窗，页面宽度未超过视口；宽表在容器内滚动。部分导航快速连续点击发生转场竞争，改为等待唯一标题后逐页确认。结束时重置视口。首次切换视口后立即截取的存储／风险截图发生缩放异常，已移除；保留稳定状态下的软件编辑窄屏截图。
8. 页面开发控制台检查未返回 error／warn。自动化定位遇到隐藏 switch 输入框与转场重复弹窗，改点可见开关区域、限定弹窗并等待关闭后完成验证，没有将失败尝试记为成功。

下载清单实际路径由浏览器返回：`D:\Downloads\classaegis-demo-manifest-8cd3b680-3e61-4685-9d19-22c49badc6a8.json`。该文件仅含演示计数与范围，已在页面完成导出后重新载入校验。

## 截图

- [软件规则编辑](screenshots/terminal-applications-editor.jpg)
- [软件匹配测试](screenshots/terminal-applications-test.jpg)
- [网址设置](screenshots/terminal-websites-editor.jpg)
- [清理保护预览](screenshots/terminal-cleanup-preview.jpg)
- [还原草稿](screenshots/terminal-restore-editor.jpg)
- [风险复核](screenshots/terminal-risk-review.jpg)
- [风险主页面](screenshots/terminal-risk-page.jpg)
- [分类存储](screenshots/terminal-storage-capacity.jpg)
- [恢复前检查](screenshots/terminal-storage-restore-check.jpg)
- [窄屏策略编辑](screenshots/terminal-policy-mobile.jpg)

## 未验证与实现边界

真实软件进程阻止、网络过滤、Linux 窗口拦截、终端真实扫描／清理／迁移、自动调度、冻结驱动及 UWF／Overlay 实际部署、AI 模型与采样、真实媒体留档与清理均未实现或验证。演示清单不是可恢复备份包，摘要只提供完整性检查，不是签名或可信来源证明；演练不验证真实数据库可恢复性。本轮未运行服务端、真实 Core、EMQX、MySQL 或 Linux 集成验收，既有真实备份流程也未重新联调。
