# 设备巡视前端验收

日期：2026-11-14。浏览器：Microsoft Edge headless；地址：`http://127.0.0.1:1423/?demo=1#patrol`。

## 命令

```powershell
cd E:\ClassAegis\classaegis-server\web
npm test
npm run build
$env:CAMPUS_PLAYWRIGHT='C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'
node scripts/verify-patrol-ui.mjs
```

## 结果

- `npm test`：11 项通过。
- `npm run build`：Vite 构建成功，1616 个模块转换；保留现有大包体提示（JS gzip 约 399 kB，未做拆包优化）。
- `verify-patrol-ui.mjs`：36 项通过，包含 1440、1024、390 三种宽度；业务 API 请求数为 0；页面 JavaScript 异常数为 0。
- 真实媒体连接、设备控制、计划调度、摄像头可访问性和后端记录持久化未在演示验收中声明通过。

## 截图

`docs/screenshots/patrol-v2-desktop.png`、`patrol-v2-room.png`、`patrol-v2-records.png`、`patrol-v2-lesson.png`、`patrol-v2-plans.png`、`patrol-v2-mobile.png`、`patrol-v2-mobile-room.png`。

`patrol-v2-failure.png` 是中途测试选择器失败时留下的调试截图，不代表当前页面失败。
