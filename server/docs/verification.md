# SP 首期实施验证记录

验证日期：2026-11-12（Asia/Shanghai）。本记录区分已执行的检查和仍待环境补齐的验收。机器可读结果由实际 Surefire/Failsafe XML、JAR 文件和烟测摘要生成，见 [verification-results.json](verification-results.json)。未提交、推送或发布。

本页保留 Java 17 / Boot 3 首期验证的历史结果。后续 Java 25 / Boot 4 通信优化构建、JAR 和压测结果见 [通信升级验证](communication-verification.md)，不能用本页旧 JAR 的哈希描述新产物。

## 1. 环境与构建

实际环境：Windows、Java 17.0.20.1、Go、独立 MySQL 8.4.0。PATH 中没有 Maven、Docker；已在工作区准备官方 Maven 3.9.9 和 MySQL 8.4.0，未安装系统服务。Wrapper 由 Maven 插件生成，固定 3.9.9 下载地址及 SHA-256。依赖下载完成后使用工作区 Maven 离线构建。

实际执行：

```powershell
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13316/sp_test?serverTimezone=UTC'
& 'E:\ClassAegis\.tools\apache-maven-3.9.9\bin\mvn.cmd' -o -B -ntp `
  -f 'E:\ClassAegis\classaegis-server\server\pom.xml' `
  '-Dmaven.repo.local=E:\ClassAegis\.tools\m2' verify `
  *> 'E:\ClassAegis\.tools\server-acceptance-final.log'
```

结果：2026-11-12 21:32:47 构建成功，耗时 47.321 秒。8 项单元测试、13 项真实 MySQL 集成测试通过，0 失败、0 错误；1 项真实 EMQX 测试跳过。可执行 JAR 为 `server/target/classaegis-server-0.1.0-SNAPSHOT.jar`，大小及 SHA-256 见生成的 JSON。

Flyway 已在真实 MySQL 8.4.0 执行 V1 建表，并在后续启动和测试中校验迁移。当前 Boot 管理的 Flyway 会提示其最新测试支持版本为 MySQL 8.1；本次迁移和事务测试通过，不将该结果扩展为所有 MySQL 8.4 场景都已验证。

## 2. 自动化验证范围

| 类别 | 已执行内容 |
|---|---|
| 单元测试 | AES-GCM、递归 JSON 排序、数字和转义保真、参数约束、云 HTTPS 地址限制、退避与 Retry-After、脱敏规则 |
| 真实 MySQL | 并发核销仅一台成功、迁移和唯一约束、设备凭据轮换恢复、大小写能力名心跳、重复及迟到回执、未认领过期与执行超时 |
| 认证隔离 | 管理员／设备凭据互换拒绝、设备越权拒绝、只读角色禁止下发、Broker HTTP 授权拒绝跨校／跨设备／通配 topic |
| 模拟云端 | 注册及轮换遇 503 后身份不变、云断开时本地下发仍成功、整页入库与游标回滚、重复页不生成新任务、ACK 成功前禁止补拉、ACK 503 后重建 worker 恢复、过期／跨校／未知设备拒绝、outbox 重建 worker 后沿用身份及请求体、永久错误隔离、200 但缺少 accepted:true 时保留批次 |

模拟云端由测试内环回 HTTP 服务提供。注册／轮换测试使用 503 模拟响应失败并断言请求 ID 复用，未运行真实云端的注册码核销或令牌核销数据库；不能据此宣称真实云端已符合幂等契约。

## 3. Go 跨语言验签

Java 单元测试实际生成 `target/go-vectors.json`，包含 6 组：空对象、嵌套排序、大整数／指数／负零／小数字面量、中文及 HTML／控制符转义、Unicode 键序、嵌套数组。

```powershell
$env:SP_CONTRACT_VECTORS='E:\ClassAegis\classaegis-server\server\target\go-vectors.json'
cd E:\ClassAegis\classaegis-service
go test ./internal/core -run TestSPJavaSignatureContract -count=1 -v
go build ./...
go vet ./...
```

以上命令均已成功执行。验签测试直接调用真实 Core 的 `CanonicalForCommand`、`Verify`、`ParseLoose` 和 `MarshalCanonical`；最新一次验签日志保存于 `E:\ClassAegis\.tools\go-sp-contract.log`。

## 4. 真实 Core／Ability 烟测

使用真实 Core 和 Ability 二进制、独立 DPAPI 数据目录、真实 MySQL 与环回 NanoMQ，仅执行安全的 `DEVICE_INFO`。SP HTTP 绑定 `127.0.0.1:18090`、MySQL 绑定 `127.0.0.1:13316`、NanoMQ 绑定 `127.0.0.1:18884`，云功能关闭，Redis 未运行。未调用锁屏、重启、清理或媒体采集。

启动命令使用以下参数；密钥通过文件及环境变量传入，不写入本记录：

```powershell
java -jar E:/ClassAegis/.tools/sp-smoke/server.jar --server.port=18090 --server.address=127.0.0.1
$env:ProgramData='E:\ClassAegis\.tools\sp-smoke\agent-data'
& 'E:\ClassAegis\.tools\sp-smoke\core.exe' -config 'E:/ClassAegis/.tools/sp-smoke/secrets/agent.toml'
```

任务通过管理员登录、激活码和设备激活接口建立凭据，再用 `Invoke-RestMethod` 调用 `POST /api/v1/commands` 及 `GET /api/v1/commands/{taskId}`，检查目标和回执历史。请求设置超时，不输出令牌和设备密钥。

| 场景 | 实测结果 |
|---|---|
| MQTT 及 SP 重启恢复 | SN `SP-REAL-CORE-3`；任务 `5296e824-3a6a-4284-9476-11dc9dae346a` 在 SP 重启前已落库，重启后返回 EXECUTING、SUCCESS，目标 SUCCESS |
| HTTP 独立补拉 | 停止 Core 后创建新任务，并在专用测试库把该队列 MQTT 的 next_attempt_at 延后 10 分钟；SP 保持回执订阅。重启 Core 补拉任务 `dd787ffa-fe64-49b5-b083-730a5c1f1044`，pendingSeq 推进到 4，目标 SUCCESS，回执 EXECUTING、SUCCESS；SQL 查询确认该任务 MQTT 投递 attempts=0 |
| 双通道重复 | Core 日志出现 duplicate msgId skipped；同一消息未生成新任务，HTTP 补拉推进游标 |

摘要位于 `E:\ClassAegis\.tools\sp-smoke\task-summary.json` 和 `http-only-live-summary.json`，也已复制到生成的验证 JSON。实际 Core 日志在测试数据目录的 `oneclassmesh/logs` 下。烟测执行后，最新云批次确认检查另经完整 Maven verify 验证。

另一次关闭 SP MQTT 订阅的实验中，Core 已推进 HTTP 游标，但没有观察到 NanoMQ 恢复全部回执。因此未把“SP Broker 会话离线后的回执恢复”列为通过；该场景需使用真实 EMQX 持久会话继续验收。

## 5. 边界与待验收

- 真实 EMQX 认证、ACL 和 TLS、Docker Compose 全栈启动尚未执行；`BrokerIntegrationIT` 因 Docker 不可用明确跳过。NanoMQ 消息闭环和 HTTP 授权测试不能替代它们。
- 云端真实服务尚不存在；v0.2 是实现及模拟服务使用的草案，真实云端联调待实施。
- WebSocket 已实现服务端 JWT 握手鉴权和提交后推送，未验收浏览器页面；浏览器票据方案、管理页面及密码变更接口不在本次交付范围。
- 三个 PowerShell 脚本已通过语法解析；部署证书生成脚本及容器配置尚未在 Docker 中运行。
- Windows 烟测中沙箱账号无法使用 Administrator 的 DPAPI 凭据，已改用同一 Windows 账号及独立测试数据目录运行。曾出现激活成功、Core 本机保存凭据失败后激活码已核销；设备重新激活恢复流程需跨仓补充。
- 现有 Core 的去重落盘、执行与回执并非原子事务，不能保证任意崩溃条件下设备动作恰好执行一次。首期只承诺 SP 持久化、幂等接收和可恢复投递。
- deviceSecret 首期保持稳定，仅轮换 MQTT／HTTP 连接令牌；完整签名密钥切换需 Core 双密钥确认契约。
- Windows 验证时曾覆盖运行中的 target JAR，造成打包重命名失败；已停止该进程，改用 JAR 副本运行并重新完成构建。不要在运行 target JAR 时执行覆盖打包。

测试密钥、密码、临时数据库和日志仅留工作区忽略目录，不提交到仓库。测试进程在验收结束后停止，MySQL 正常关闭；未安装常驻系统服务。
