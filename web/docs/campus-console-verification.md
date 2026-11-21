# 第一批控制台页面交付与验证

日期：2026-11-13。沿用 Vue 3、Element Plus、Vite 和现有校园控制台设计，自行实现；未复制第三方项目代码或素材。

## 已接入

1. 通知中心：发送表单、六种显示方式、级别／有效期、分页设备选择、能力过滤、静默覆盖确认、模板编辑及 revision 冲突提示、通知详情、逐设备回执及事件历史。
2. 设备配置：按勾选字段生成 patch、设备选择、逐设备前后差异预览、十分钟有效期、整批提交和冲突处理、配置版本与实测对账。
3. 诊断中心：采集请求与持久化记录、设备过滤、报告列表和详情、纯文本安全显示、行搜索、完整报告下载。

新页面分别位于 `src/components/campus/NotificationsPage.vue`、`ConfigurationsPage.vue`、`DiagnosticsPage.vue`。设备选择、分页、只读演示数据和页面轮询单独复用；离开页面暂停轮询。未新增依赖。

管理员与运维可以写入，审计账号只读。真实登录不会请求无权限的云端管理接口；服务端权限检查继续生效。演示模式实际写入按钮禁用；配置预览为本地示例，无业务 API 请求。

通知发送将请求 ID 和完整请求体保存在当前浏览器 sessionStorage，响应不确定时锁定内容，重试保留身份。换新草稿需提示核对，避免重复通知。登录过期后返回登录页。正文与诊断文本只做文本插值，不使用 HTML 注入。

## 实际执行与产物

```powershell
# E:\ClassAegis\classaegis-server\web
npm test
npm run build

# 浏览器脚本使用已安装的 Playwright 和 Edge；不新增 package 依赖
$env:CAMPUS_PLAYWRIGHT='C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'
node scripts/verify-campus-ui.mjs

# 真实页面写入联调：只允许以 test 结尾的隔离库，凭据不写入结果文件
$env:CAMPUS_TEST_DATABASE='campus_console_test'
$env:CAMPUS_ADMIN_PASSWORD_FILE='E:/ClassAegis/.tools/console-smoke/admin.password'
$env:CAMPUS_MYSQL_BIN='E:/ClassAegis/.tools/mysql-8.4.0-winx64/bin/mysql.exe'
node scripts/verify-campus-live.mjs
```

- `npm test`：8 项通过，覆盖字段白名单选择、零与 false、静默时段清空／跨午夜、非法参数、Unicode、能力过滤和结构归一化。
- `npm run build`：通过，`web/dist` 生成静态页面。现有 Element Plus 主包构建仍有超过 500kB 的提示。
- 服务端 `mvn verify`：17 项单元测试、33 项真实 MySQL 8.4 集成测试通过，无跳过（含原 Java→Go 联调）。新增测试覆盖诊断请求查询、权限、分页和设备名称字段。
- 后续 `mvn -DskipTests package`：通过，将最新 `web/dist` 收入 `server/target/classaegis-server-0.1.0-SNAPSHOT.jar`。
- 实际 Edge 浏览器只读演示检查及 390／1024／1440px 布局：详见 `campus-ui-browser-results.json`。
- 实际 JAR 同源页面 + Java API + MySQL 写入联调：详见 `campus-ui-live-results.json`。验证模板持久化、服务端已接收但响应丢失后刷新重试、配置整批提交、版本冲突、回执、诊断及角色权限。

Maven 实际完整命令（位于 `server` 目录）：

```powershell
$env:JAVA_HOME='E:/ClassAegis/.tools/jdk25/jdk-25.0.5+8'
$env:TEMP='E:/ClassAegis/.tools/test-temp'; $env:TMP=$env:TEMP
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13316/campus_operations_test?serverTimezone=UTC'
$env:SP_TEST_DB_USER='root'; $env:SP_TEST_DB_PASSWORD=''; $env:SP_GO_CONTRACT='true'
& E:/ClassAegis/.tools/apache-maven-3.9.9/bin/mvn.cmd -o -s E:/ClassAegis/.tools/maven-proxy-settings.xml '-Dmaven.repo.local=E:/ClassAegis/.tools/m2' '-DargLine=-Djava.io.tmpdir=E:/ClassAegis/.tools/test-temp' '-Dit.test=CampusOperationsIT' verify
```

服务端日志：`E:/ClassAegis/.tools/console-server-verify.log`、`console-package.log`。JUnit 结果位于 `server/target/surefire-reports`、`failsafe-reports`。

截图：`screenshots/campus-notifications.png`、`campus-configurations.png`、`campus-configuration-preview.png`、`campus-diagnostics.png`、`campus-mobile.png`。截图使用示例数据，不包含真实凭据。

## 验证边界

真实写入联调使用隔离测试设备，能力通过测试数据库设置，设备事件／配置实测／诊断报告由测试 HTTP 请求模拟；没有驱动真实 Windows 弹窗或音频硬件，没有本批 EMQX 或 Linux 实机验收。界面采用轮询，未新增 WebSocket 通道。屏幕巡视媒体、软件／网站采集及周报仍沿用原有未接入提示。
