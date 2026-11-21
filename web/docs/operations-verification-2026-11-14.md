# 01／02／15／23／32 首版验收

日期：2026-11-14。范围：场地资产、周期计划、多作息课表、健康异常、校内数据库备份，包含真实服务端及控制台。没有新增客户端或媒体服务。不是整个项目已全部完成的声明。

## 环境

- Windows，JDK `E:\ClassAegis\.tools\jdk25\jdk-25.0.5+8`，实际构建 Maven 3.9.9（使用本地已缓存发行版，非本轮执行Wrapper下载），Spring Boot 4.1.2。
- 实际MySQL 8.4，独立数据目录`.tools/ops-mysql-data`，仅环回`127.0.0.1:13317`。测试库`sp_operations_test`，独立预览库`sp_operations_preview`；未使用用户部署数据库。
- 空库恢复测试生成随机`sp_ops_restore_<UUID>_test`，只在finally清理测试自己创建的库。
- 最终预览：`http://127.0.0.1:18086`，仅环回；lean，MQTT关闭、云关闭、512MiB最大堆。JAR复制到`.tools/ops-preview-runtime/server.jar`运行，避免Windows锁住构建输出；不是生产部署。
- 预览有三台已激活的虚拟测试设备OPS-PREVIEW-001/002/003，均离线。没有真实设备成功执行回执。

## 实际执行命令与结果

前端（web目录）：

```powershell
npm run test *> docs/operations-web-test.log
npm run build *> docs/operations-web-build.log
```

结果：34项测试，34通过，0失败/跳过；Vite构建通过。新增五页按页分块，约6–19kB；主包约1291.57kB/gzip423.88kB，仍有大于500kB警告，本轮没有宣称解决全站包体问题。

服务端（server目录）：

```powershell
$env:JAVA_HOME='E:\ClassAegis\.tools\jdk25\jdk-25.0.5+8'
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13317/sp_operations_test?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC'
$env:SP_TEST_DB_USER='root'
$env:SP_TEST_DB_PASSWORD=''
$env:SP_TEST_ALLOW_RESTORE_DATABASE='true'
$env:TEMP='E:\ClassAegis\.tools\test-temp'
$env:TMP=$env:TEMP
& 'E:\ClassAegis\.tools\apache-maven-3.9.9\bin\mvn.cmd' -o -s E:\ClassAegis\.tools\maven-proxy-settings.xml '-Dit.test=OperationsIT' verify *> target/operations-verify.log
```

上述root空密码仅是本轮环回隔离测试MySQL，不是部署建议。测试会清理专用测试库内业务数据，禁止改成部署数据库。

最终执行结束时间19:51:20，BUILD SUCCESS。Surefire 21项单元测试，Failsafe OperationsIT 30项真实MySQL集成测试（包含继承的已有校园闭环测试），均0失败/错误/跳过。包括：

- 资产批次回滚、版本冲突、引用删除保护、设备教室映射、在线状态筛选、跨校拒绝。
- 计划并发扫描去重、手动requestId幂等、过时漏时段跳过。
- 唯一启用课表、xlsx预览不写库、课程解析；单元覆盖跨作息教师撞课及DST跳变。
- 异常确认保留、离线不误恢复、指标恢复后追加事件。
- 加密快照、篡改拒绝、启动中断状态恢复、分块完整认证。
- 实际恢复到独立空MySQL库，72行；保持外键及生成列约束；第二次覆盖恢复被拒绝。
- 权限与1MiB请求限制；xlsx中文/转义往返和无效格式拒绝。
- 前端额外覆盖按教室而非设备ID关联课程，保留离线设备、不补造教师。

恢复复测曾发现无排序快照导致教室先于楼层写入、触发自引用外键错误，已修复为楼栋→楼层→教室顺序。测试显式构造子节点UUID小于父节点的数据并验证全部6个场地恢复，最终通过。打包也曾因运行中的JAR被Windows占用失败，停止本轮预览后重包通过；最终运行使用副本。

PowerShell解析器验证`deploy/init-deployment.ps1`、`deploy/native/bin/init.ps1`、`server/scripts/new-local-secrets.ps1`，语法通过。未运行Docker/Linux部署。最终预览HTTP GET `/`返回200并引用最终前端资源`index-BRuFtKqb.js`。

## 实际页面操作

通过浏览器操作真实服务，不是demo数据：

| 页面 | 实际观察 |
| --- | --- |
| 场地资产 | 三层场地及三台测试设备；修改001备注保存，刷新仍保留 |
| 周期计划 | 创建停用DEVICE_INFO计划，选001设备；后5次预览为11/16–20每天18:00；保存后显示列表 |
| 多作息课表 | 创建学期、复制第二套“冬季作息”、关联教室、新增语文/测试教师，保存返回2套作息/1教室/1课程，与已保存版本一致 |
| 健康异常 | 001离线异常确认后从待处理移到已确认；记录显示OPEN/ACKNOWLEDGED时间线，未误标恢复 |
| 存储备份 | 最终版本点击立即备份，观察QUEUED→COMPLETED；49行业务数据；恢复前校验返回33张表/49行，完整性与版本校验通过 |

课表浏览器验收发现列表日期少一天，已改SQL返回YYYY-MM-DD字符串；最终代码构建与数据库测试通过，最终日期显示未再登录浏览器复验。真实课表到点播的最新关联经过构建及匹配单测，最终点播UI尚未验收。浏览器日志检查时没有应用warn/error；不等于全站所有操作零错误。

截图（保存时的实际页面，不能当成所有后续小修均经过UI验收）：

- [资产](screenshots/operations-assets.jpg)
- [周期计划](screenshots/operations-schedules.jpg)
- [课表编辑器](screenshots/operations-timetable-editor.jpg)
- [异常事件](screenshots/operations-health.jpg)
- [最终备份完成与校验](screenshots/operations-storage.jpg)

## 未执行及边界

- 自动审批拒绝了持续启用测试计划，理由是未明确授权该启用操作；取消确认后计划仍停用。没有绕道通过API启用。启停和执行由集成测试覆盖，浏览器未执行DEVICE_INFO，终端未连接。
- 设置390×844视口时会话过期，登录页可见；自动审批拒绝重新登录测试管理员，理由是当前授权未明确覆盖登录。未绕道取新令牌。默认视口已恢复，业务页窄屏验收未完成；不能记为通过。
- xlsx上传、策略编辑保存、最终日期及点播UI未通过完整浏览器流程，服务端相关行为由上述测试覆盖。未运行1024px页面检查。
- 本轮没有真实EMQX/Core、真实云端、Docker/Linux实机验证，也没有并发性能压测或生产RSS测量；不能声称全量部署/三端性能已验收。
- 01导出是当前页；02仅五个现有动作；23规则分依赖客户端已有指标；32数据库快照不含媒体/安装包/密钥，不实现原厂AC、媒体磁盘统计或跨版本恢复。
- 管理WebSocket安全票据仍未实现，新页使用轮询。异常事件详情首版未分页。

配置、API和离线恢复操作见 [运维说明](../../server/docs/operations-reference.md)。
