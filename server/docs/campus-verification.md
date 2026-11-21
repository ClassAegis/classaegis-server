# 第一批校内业务验证记录

日期：2026-11-13。环境为 Windows、JDK 25、Go、真实 MySQL 8.4.0。测试使用专用 campus_operations_test 数据库，没有连接生产库。来源为本轮实际命令和生成报告，不代表物理教室验收。

## 最终结果

| 验证 | 实际结果 |
|---|---|
| Maven 单元测试 | 17 项通过，0 失败、0 错误 |
| CampusOperationsIT | 32 项通过，0 失败、0 跳过；包含现有校内/云契约回归 |
| MySQL 迁移 | V1/V2/V3 从空测试库实际执行成功；后续运行校验通过 |
| Java→Go 校内业务联调 | 通过；真实 HTTP/MySQL、Java 签名、Go Dispatcher、Core/Ability 和持久化队列 |
| Go 全量测试 go test ./... | 83 项通过、6 项条件跳过、0 失败；逐包结果见 JSONL |
| Go 验证 Java 测试向量 | 单独运行 TestSPJavaSignatureContract，通过 |
| Go vet | campus/core/ability/notification 通过 |
| Windows 构建 | Core 和 Ability 可执行文件生成 |
| Linux 交叉编译 | core、campus 测试二进制生成；未在 Linux 执行 |
| 服务端产物 | Spring Boot 可运行 JAR 生成 |

Go 全量测试跳过项包括软件注册表测试、QoS 注册表测试、两项真实通知窗口测试、需要外部环境的校内联调和签名向量测试。其中后两项分别在 Java 联调套件和单独签名命令中实际运行通过；硬件/桌面测试仍未执行。

校内联调替换了桌面渲染器和音频硬件，不弹窗、不修改本机音量。测试使用现有 HTTP 离线补拉读取 Java 签名消息；MQTT 未启动时 Core 回执先落盘，再交给 Java 生产回执处理器断言。此结果不能表述为真实 EMQX、真实人工点击或现场音频验证。

## 覆盖内容

- 通知创建幂等、逐设备越权拒绝、事件重复/乱序、终态不回退、整批失败回滚。
- 静默时段二次确认、模板乐观锁、设备能力检查、通知过期不显示。
- 批量预览不修改事实，版本冲突整批回滚，并发预览仅一份成功提交，提交响应恢复重试。
- 配置旧报告不回退，实测与期望不同标记 DRIFTED；Ability 重启恢复版本，实际漂移重新应用。
- 诊断请求限频、归属校验、报告幂等、UTF-8 大小限制、总存储预算清理、客户端/SP 脱敏。
- AUDITOR 无写权限、管理员凭据不能当设备令牌、超大 JSON 请求拒绝。
- 客户端事件断网与重启后身份不变，确认后删除，永久拒绝保留隔离原文，认证错误不删项。
- 设备 HTTP 不跟随重定向，诊断重试复用已有快照。
- 原有设备激活、凭据轮换、命令与云契约测试保持通过。

容量测试暴露了初版脱敏规则对长连续文本的性能问题，已增加边界限制，并新增 256KiB 连续文本两秒内处理的回归。并发配置测试也修复了默认事务隔离下读取旧快照的问题。最终报告以全部修复后的运行结果为准。

## 实际执行命令

在 E:/ClassAegis/classaegis-server/server：

```powershell
$env:JAVA_HOME='E:/ClassAegis/.tools/jdk25/jdk-25.0.5+8'
$env:TEMP='E:/ClassAegis/.tools/test-temp'
$env:TMP=$env:TEMP
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13316/campus_operations_test?serverTimezone=UTC'
$env:SP_TEST_DB_USER='root'
$env:SP_TEST_DB_PASSWORD=''
$env:SP_GO_CONTRACT='true'
& E:/ClassAegis/.tools/apache-maven-3.9.9/bin/mvn.cmd -o `
  -s E:/ClassAegis/.tools/maven-proxy-settings.xml `
  '-Dmaven.repo.local=E:/ClassAegis/.tools/m2' `
  '-DargLine=-Djava.io.tmpdir=E:/ClassAegis/.tools/test-temp' `
  '-Dit.test=CampusOperationsIT' verify
```

本机已有 Maven 缓存来自 verified-central-proxy 仓库 ID，因此使用现有 settings 离线构建；未更新依赖版本。可重复入口 scripts/verify-campus.ps1 默认调用仓库 Maven Wrapper，也可通过参数指定现有 Maven、settings 和缓存目录。脚本只接受库名包含 test 的隔离数据库，测试会清理其中业务表。脚本本身完成 PowerShell 语法解析校验；最终验收执行的是上面的实际 Maven 命令。

在 E:/ClassAegis/classaegis-service：

```powershell
$env:GOCACHE='E:/ClassAegis/.tools/go-cache'
$env:GOMODCACHE='E:/ClassAegis/classaegis-service/.gomodcache'
$env:TEMP='E:/ClassAegis/.tools/test-temp'
$env:TMP=$env:TEMP
go test -json ./...
go vet ./internal/campus ./internal/core ./internal/ability ./internal/notification
go build -o E:/ClassAegis/.tools/campus-artifacts/core-windows-amd64.exe ./cmd/core
go build -o E:/ClassAegis/.tools/campus-artifacts/ability-windows-amd64.exe ./cmd/ability
$env:GOOS='linux'
$env:GOARCH='amd64'
go test -c -o E:/ClassAegis/.tools/campus-artifacts/core-linux-amd64.test ./internal/core
go test -c -o E:/ClassAegis/.tools/campus-artifacts/campus-linux-amd64.test ./internal/campus
```

签名向量验证在单独的 Windows 进程中执行，GOOS 未设置为 linux：

```powershell
$env:SP_CONTRACT_VECTORS='E:/ClassAegis/classaegis-server/server/target/go-vectors.json'
go test ./internal/core -run '^TestSPJavaSignatureContract$' -count=1 -v
```

## 结果与产物

结构化计数、SHA256、精确产物路径、日志路径见 campus-verification-results.json。

- 服务端：target/classaegis-server-0.1.0-SNAPSHOT.jar。
- JUnit：target/surefire-reports、target/failsafe-reports。
- 跨语言日志：target/campus-go-contract.log。
- 全量日志：工作区 .tools/campus-server-verify.log、campus-client-all.jsonl、campus-client-vet.log、campus-signature-contract.log。
- 客户端构建：工作区 .tools/campus-artifacts。

## 未验证边界

未执行真实 Windows 交互式弹窗/人工点击、实际音频硬件变更、Linux 运行部署和本批真实 EMQX 联调。新管理台页面本轮未实现；当前交付为服务端 API、迁移、设备处理、构建与验证产物。真实云端未参与本批校内业务验证。
