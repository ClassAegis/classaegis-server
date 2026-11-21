# 通信优化、Java 25 与 Boot 4 验证

日期：2026-11-12，Asia/Shanghai。本页追加记录后续通信优化，首期历史仍保留在 verification.md。选型见 ADR 001；机器可读结果由 `scripts/collect-communication-verification.ps1` 从真实报告和测量 JSON 生成，见 [communication-verification-results.json](communication-verification-results.json)。未提交、推送或发布。

## 实现和环境

Java 25.0.5+8、Spring Boot 4.1.2、MyBatis-Plus Boot4 starter 3.5.18、Jackson 3、Maven Wrapper 3.9.9。JDK 在工作区下载核验，未修改系统默认 Java。构建、迁移和测试实际通过；Dockerfile 改用 JDK/JRE 25 并使用 Wrapper，但未实际构建容器镜像。

指令提交后唤醒异步投递，有界并发、同设备顺序、稳定 wire；发送前以数据库条件更新占位，避免过时扫描结果重复投递。占位仅锁投递表，再做只读资格校验，降低与创建设备指令事务的锁竞争。MQTT 入站有界分区并在持久化后确认 QoS 1；Redis 刷新独立。云端心跳／凭据、拉取、ACK、上传隔离，WSS 可选协商、断线保留轮询；通知不能绕过失败退避。云响应限制 1 MiB，并限制完整响应体的总请求时间，避免收到响应头后流停滞无限占用通道。

真实 MySQL 8.4.0 在 127.0.0.1:13316，sp_test 用于会清数据的集成测试、sp_perf 用于压测、sp_smoke 用于真实 Core。NanoMQ 仅在 127.0.0.1:18884 提供无认证测试链路；SP 分别使用 18091／18090。Redis 未运行、性能测试云功能关闭。本机还有用户已安装服务与其他负载，磁盘与主机调度没有隔离，因此不能将结果当作生产容量或 SLA。

## 构建与功能验证

实际执行（下载完成后离线）：

```powershell
$env:JAVA_HOME='E:\ClassAegis\.tools\jdk25\jdk-25.0.5+8'
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13316/sp_test?serverTimezone=UTC'
& 'E:\ClassAegis\.tools\apache-maven-3.9.9\bin\mvn.cmd' -o -B -ntp `
  -s 'E:\ClassAegis\.tools\maven-proxy-settings.xml' `
  -f 'E:\ClassAegis\classaegis-server\server\pom.xml' `
  '-Dmaven.repo.local=E:\ClassAegis\.tools\m2' `
  '-DargLine=-Djava.io.tmpdir=E:/ClassAegis/.tools/test-temp -XX:+EnableDynamicAgentLoading' verify `
  *> 'E:\ClassAegis\.tools\communication-final-verify.log'
```

最终构建成功时间 22:36:02，耗时 85.0 秒。11 项单元测试、19 项真实 MySQL 集成测试通过，0 失败、0 错误；1 项 EMQX 测试因没有 Docker 跳过。JUnit 临时目录需通过 fork 的 argLine 传入，早期直接设置 Maven java.io.tmpdir 未影响测试 JVM，曾发生 Windows 清理权限错误；改用工作区临时目录后通过。

新增验证包括：

- 事务回滚不唤醒投递，提交后才唤醒；云 ACK 前 HTTP 补拉与 MQTT 均禁止。
- 有界并发、同设备首次投递顺序、PUBACK 晚于 SUCCESS 不回退终态；重建投递器沿用原 msgId；过时查询快照不能再次发送已占位记录。
- MQTT 持久化未完成不确认；数据库异常不确认并断开等待重投（模拟 Paho 传输，真实 Broker 持久会话仍待验收）。
- 慢业务上传时，拉取、接收 ACK 和心跳可同时完成；并发 401 只轮换一次；通知风暴不绕过失败退避。
- 实际环回 WebSocket 握手、Bearer 认证头、通知触发拉取提示、跨 SP 消息忽略、超限断开、重连、令牌变化重新认证及旧连接回调隔离。使用模拟协调器检查提示；云命令落库／ACK 由独立 MySQL 契约测试覆盖，不能宣称真实云端联调完成。
- 云端超限响应与响应头后停滞的流，均由客户端上限／总截止时间终止。

最终 Java 测试生成 6 组签名向量，由真实 Go Core 验证通过：

```powershell
$env:GOCACHE='E:\ClassAegis\.tools\go-cache'
$env:SP_CONTRACT_VECTORS='E:\ClassAegis\classaegis-server\server\target\go-vectors.json'
cd E:\ClassAegis\classaegis-service
go test ./internal/core -run TestSPJavaSignatureContract -count=1 -v
```

日志 `E:\ClassAegis\.tools\go-sp-contract-java25.log`。未重写现有 Go 协议序列化。

## 新旧通信测量

工具位于 tools/commbench，实际 go mod tidy、gofmt、go build、go vet。使用管理 API 激活 1000 个专用 CB fixture，每设备独立 MQTT 连接，模拟安全 DEVICE_INFO 的 EXECUTING／SUCCESS 回执。每轮批量最多 100 台，每场景一轮预热加三轮测量。新旧各场景开始前，按外键顺序清理 sp_perf 的命令／回执／审计历史并刷新 fixture 在线状态，保留同一组设备。未改变 MySQL 持久化参数。

实际运行基线与最终版本分别使用 `.tools/run-commbench-suite.ps1 -Label before` 和 `-Label after`；脚本中逐场景执行：

```powershell
E:\ClassAegis\.tools\commbench.exe -base http://127.0.0.1:18091 -user benchadmin `
  -password-file E:\ClassAegis\.tools\sp-smoke\secrets\admin-initial.password `
  -fixture E:\ClassAegis\.tools\sp-smoke\secrets\benchmark-devices.json `
  -devices 1000 -rounds 3 -output <该场景无凭据结果JSON>
```

最终 JAR 的最后一次独立测量如下，均为毫秒。P95 为从该批管理 HTTP 请求开始，到目标 executing_at 生成的时间；该字段在处理回执事务内写入，不包含 COMMIT 返回前额外 fsync 时间。成功数另由查询最终 SUCCESS 确认。该指标包含 API／签名／数据库／Broker／模拟回执处理，不是纯网络 RTT。

| 模拟设备 | 旧版 P95 | 最终版 P95 | 最终版投递 P95 | 测量成功目标 | 重复收到 |
|---|---:|---:|---:|---:|---:|
| 100 | 2549 | 8239 | 8223 | 300 / 300 | 0 |
| 500 | 12317 | 1242 | 1236 | 1500 / 1500 | 0 |
| 1000 | 32714 | 2079 | 2074 | 3000 / 3000 | 0 |

500／1000 场景排队明显改善，但最新 100 设备 P95 回退，不能判定整体延迟达标。之前修复后的测量中 100 设备 P95 355..793ms、500 设备曾达 10585ms、1000 设备曾达 14312ms；另有一次 HTTP 请求超过客户端 30 秒上限而中止。全部诊断 JSON 保留并汇入结果文件，超时日志为 `.tools/diagnostic-client-timeout.log`。MySQL 性能摘要观察到耗时较长的写入／提交以及单次文件 I/O，但尚不能据此确定全部尾延迟的根因；后续需要隔离磁盘和主机负载后分析延迟分布及锁等待。

首轮异步实现曾有重复投递，已定位过时扫描结果竞态，增加数据库占位及回归测试后，最终三场景均为 0。该中间版本诊断数据不会充当最终结果。不承诺通用 QoS 1 完全无重复，更不承诺设备动作在任意崩溃下恰好执行一次。

集中重连通过 `commbench-reconnect.exe -devices 1000 -rounds 3 -connect-concurrency 100 -reconnect-burst` 实际执行。工具先建立连接，断开全部，再并发重连和重新订阅，之后测量命令闭环；最终构建于 22:51:25 完成复核，3000 / 3000 成功、重复收到 0，认领处理 P95 2801ms、投递 P95 2797ms，建连／重连准备 275ms。原始结果见生成 JSON 的 reconnect。connectSetupMs 包含整个建连／重连准备，不是单次 TLS 重连耗时。NanoMQ 无认证环回结果不能替代 EMQX TLS／认证压力验证。

## 真实 Core、重启与 HTTP 补拉

使用真实 Core/Ability 源码和既有测试设备 SP-REAL-CORE-3，只执行 DEVICE_INFO。DPAPI 凭据需要以原 Windows 用户读取。原 IPC 39817／39818 被 `D:\ClassAegisService` 用户服务占用，未停止这些服务；首次另选端口又遇 Windows 端口限制，最终通过 Go `-overlay` 仅将 IPC 常量改为已经验证可绑定的 28017／28018，协议与命令实现不变。源码仓未改端口。

实际构建及执行：

```powershell
go build -overlay E:\ClassAegis\.tools\sp-smoke\ipc-overlay.json -o E:\ClassAegis\.tools\sp-smoke\core-isolated.exe ./cmd/core
go build -overlay E:\ClassAegis\.tools\sp-smoke\ipc-overlay.json -o E:\ClassAegis\.tools\sp-smoke\ability-isolated.exe ./cmd/ability
E:\ClassAegis\.tools\core-java25-smoke.ps1 -Mode mqtt
E:\ClassAegis\.tools\core-java25-smoke.ps1 -Mode restart-http
```

| 场景 | 已观察结果 |
|---|---|
| MQTT 安全闭环 | 任务 66973d22-1291-4cd0-a3d9-55fb7238e57a，EXECUTING／SUCCESS，目标 SUCCESS，投递 attempts=1 |
| SP 重启后 HTTP 独立补拉 | 重启前落库任务 57e041bb-9c2a-4501-b344-03dca2826d78，关闭 SP MQTT 下发但保留回执订阅；重启 Core 后 EXECUTING／SUCCESS，目标 SUCCESS，SQL 确认 attempts=0 |

曾因测试中 Core 先于 Ability 监听而得到 E_ABILITY_OFFLINE，修正测试启动顺序、先等独立 Ability 端口监听后再启动 Core，通过上述补拉检查。此前端口冲突和启动竞态失败任务保留在专用测试库，未隐藏或删除。摘要位于 `.tools/sp-smoke/java25-*-summary.json`，已纳入生成 JSON。

## 产物和剩余边界

最终可执行文件 `server/target/classaegis-server-0.1.0-SNAPSHOT.jar`，SHA-256／大小由脚本生成，不手工抄写。performanceJar 与 finalJar 对应同一最终构建；旧基线 JAR 单独留存 `.tools/communication-baseline/server.jar`。运行时使用副本，避免覆盖 target 导致打包失败。

```powershell
cd E:\ClassAegis\classaegis-server\server
.\scripts\collect-communication-verification.ps1 `
  -EvidenceDirectory E:\ClassAegis\.tools\communication-baseline `
  -SmokeDirectory E:\ClassAegis\.tools\sp-smoke
```

真实 EMQX 认证／ACL／TLS／持久会话和 Docker Compose 尚未验收，生产 WSS 与真实云服务联调尚未执行。文件分发、设备升级、媒体链路和管理页面保持后续范围。当前性能目标仍未全部达成，尤其需要处理小负载尾延迟和一次请求超时；不得将本页解释为生产发布批准。

测试密钥和 fixture 留在忽略目录；收尾已核验归属并停止本任务 SP、NanoMQ、临时 Central 转发器，MySQL 经 mysqladmin 正常关闭，五个相关测试进程均已退出。未操作已安装的 ClassAegisService，未 commit/push。
