# 33—44扩展接口与控制台验收

日期：2026-11-15；Windows / PowerShell；工作区`E:/ClassAegis`。覆盖[用户选定的33—44](seewo-feature-gap-audit-2026-11-15.md)服务端与页面；[API与逐项实现边界](../../server/docs/feature-extensions-api.md)。不代表原01—32所有演示已接入真实后端。

## 实际交付

- 新增`extensions`包：策略、上报/统计、教师授权/个人中心、退出认证、图片素材与密钥清除；V5/V6共11张表，纳入校内加密备份表序列。
- 控制器注解生成[38个路由](../../server/docs/feature-extensions-routes.json)：31个管理、7个设备入口。共用原CommandService签名/持久化投递，不新增旁路任务队列。
- 控制台“能力与设置”七分区：终端策略、教学统计、软件资产、风险与审核、网络诊断、教师权限、个人中心。相关旧菜单增加入口；真实模式接真实数据，演示模式使用隔离的会话数据。
- 严格字段与范围校验、角色/设备凭据隔离、版本冲突、稳定请求身份、报告/回执去重、旧清单不回退、风险最终复核、一次退出核销、设备能力拒绝。
- 真实PNG/JPEG入库/预览/选择/删除；产品密钥加密、设备归属取回与定时擦除，未进入任务载荷或云上传。

## 自动验证

| 检查 | 实际结果 |
| --- | --- |
| Java单元测试 | 26项通过，失败/错误0；含5项扩展校验测试 |
| FeatureExtensionsIT | 34项通过（含继承的22项校内回归），真实MySQL8.4 |
| OperationsIT | 30项中29通过、1跳过；缺少`SP_TEST_ALLOW_RESTORE_DATABASE`，未运行破坏性空库恢复验收 |
| 集成合计 | 64项、63通过、1条件跳过，失败/错误0；Maven BUILD SUCCESS |
| 前端npm test | 91项全部通过，含6项扩展测试 |
| 前端生产构建 | 成功；主包与ExcelJS仍有>500KB构建提示 |
| 最终JAR打包 | 前端最终构建完成后执行，BUILD SUCCESS，包含最新页面 |

服务端测试覆盖并发同请求下发只创建一份任务、旧能力拒绝/通用API不能绕过、设备越权/角色与凭据分域、报告冲突与乱序、教师统计、风险通知及最终复核、职务同步来源只读与批量撤权、退出核销重试、密钥加密/归属/到期、网络结果任务归属、迟到回执不回退、回执重试不重复写历史、图片字节/设备权限/引用中拒删、个人偏好版本及到期密钥擦除。

服务端实际命令（独立测试库，不是业务库）：

```powershell
$env:JAVA_HOME='E:/ClassAegis/.tools/jdk25/jdk-25.0.5+8'
$env:TEMP='E:/ClassAegis/.tools/test-temp'
$env:TMP=$env:TEMP
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13316/sp_extensions_test?serverTimezone=UTC'
$env:SP_TEST_DB_USER='root'
$env:SP_TEST_DB_PASSWORD=''
Set-Location E:/ClassAegis/classaegis-server/server
& E:/ClassAegis/.tools/apache-maven-3.9.9/bin/mvn.cmd -o -B -ntp `
  -s E:/ClassAegis/.tools/maven-proxy-settings.xml `
  '-Dmaven.repo.local=E:/ClassAegis/.tools/m2' `
  '-DargLine=-Djava.io.tmpdir=E:/ClassAegis/.tools/test-temp -XX:+EnableDynamicAgentLoading' `
  '-Dit.test=FeatureExtensionsIT,OperationsIT' verify
```

前端实际命令（工作目录web）：

```powershell
npm test
npm run build
```

前端构建完成后，服务端实际再次打包：

```powershell
& E:/ClassAegis/.tools/apache-maven-3.9.9/bin/mvn.cmd -o -B -ntp `
  -s E:/ClassAegis/.tools/maven-proxy-settings.xml `
  '-Dmaven.repo.local=E:/ClassAegis/.tools/m2' -DskipTests package
```

原始证据：[Maven最终验证](../../server/docs/verification/extensions-maven-2026-11-15.log)、[最终打包](../../server/docs/verification/extensions-package-2026-11-15.log)、[前端测试](extensions-tests-2026-11-15.log)、[前端构建](extensions-build-2026-11-15.log)。JAR产物为`server/target/classaegis-server-0.1.0-SNAPSHOT.jar`。

## 浏览器实际检查

用独立`sp_extensions_preview`数据库、`127.0.0.1:18095`启动最终JAR。云、MQTT、投递与运维调度关闭；管理员通过初始化命令创建，密码随机生成放本机`.tools/extensions-preview-runtime/admin-password.txt`，未写入本文或日志。预置一个设备和USAGE/INVENTORY/RISK三条测试报告；**这些是API夹具，不是Core、模型或真实教学采集结果**。

已实际操作：

1. UI登录、创建桌面策略草稿，刷新后保留；上传真实PNG，选择壁纸及设备，保存为第2版，刷新后壁纸/目标仍在。
2. 对未声明`extensions.policy.desktop.v1`的测试设备下发，显示明确能力错误，执行记录仍为空。
3. 教学统计显示夹具2400秒（0.7小时）、2次使用、3次拦截；软件清单展开显示测试软件/运行/合规/系统未知授权状态。
4. 人工复核风险事件并保存说明，页面显示最终结论；网络页点击环境检查显示安全上下文、HTTPS入口及音视频/WebRTC API状态。
5. 教师目录创建和职务/教室表单入口；个人显示名保存并刷新保持。职务同步与批量撤权的服务端正确性由IT覆盖，本次未逐个走完其浏览器流程。
6. 390×844视口个人中心：文档scrollWidth375，小于视口390，三个面板clientWidth与scrollWidth均345，没有整页横向溢出；模块标签栏自身允许横向滚动。完成后恢复默认视口。
7. 最终策略弹窗body clientWidth=scrollWidth=688，已无横向溢出；最终浏览器捕获error/warn日志为空。

截图：

- [策略编辑器](screenshots/extensions-policy-editor.jpg)
- [网络诊断](screenshots/extensions-network.jpg)
- [390px个人中心](screenshots/extensions-account-mobile.jpg)

## 发现与修复

- 首次Maven被Windows临时目录清理权限阻断；设置工作区TEMP/TMP和java.io.tmpdir后完成。失败轮次未记为通过。
- 并发下发测试发现MySQL旧事务快照导致重复唯一键；调整先锁学校再读账号、幂等记录使用锁定读，复测通过，未用JVM synchronized掩盖数据库问题。
- 实际页面发现壁纸选择器撑出半栏，横向滚动裁掉左侧控件；改素材区独占一行、限制宽度并换行，重新构建打包和浏览器验证。
- 浏览器对隐藏input直接check发生超时；检查状态后改点击可见checkbox标签，目标选择与保存成功。曾有弹窗关闭动画期间点击背景导航未切换；等实际页面状态后重新操作完成。没有把超时当作交互通过。
- 多行配置改用独立草稿保留换行；个人表单深watch避免轮询覆盖；密钥弹窗关闭清空输入及请求身份缓存。

## 尚未验证或实现的部分

本轮未接入真实Core的扩展动作、真实EMQX鉴权与投递、软件更新源/系统激活器、AI模型/风险采样/实际干预、USB传感器、网络探测服务、媒体会话、外部推送。教师授权记录仍需未来媒体/远控接口消费；不能认定这些权限已端到端生效。静默偏好只存储，不隐藏历史收件箱。风险留证天数为终端参数，服务端自动保留期清理尚未新增。

Linux原生运行、Windows服务安装、跨平台终端执行与资源占用没有在本轮重测；沿用既有JAR部署方式，不虚报Linux全功能已验证。离线恢复条件测试明确跳过。既有WebSocket票据/媒体等边界见原接口文档。

本轮独立预览及MySQL测试进程在验收后关闭，数据、密钥和日志保留本机`.tools`供后续复验；未停止或清理其他环境。可用`.tools/start-extensions-preview.ps1`在测试MySQL启动后恢复预览；不要再次对已初始化库执行`-Initialize`。
