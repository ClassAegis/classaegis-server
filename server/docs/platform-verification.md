# 双平台准备与 Windows 实测记录

日期：2026-11-12，Asia/Shanghai。本轮保留 Spring Boot，新增 lean profile、原生运行包、Linux systemd／初始化脚本、可选 Redis 容器配置及双平台 CI。平台操作见 platform-deployment.md，决策见 adr-002-platform-runtime.md。Linux 实机尚未验收，未 commit／push／发布。

## 已执行

真实 MySQL 8.4 在独立环回 13316，sp_test 用于清数据的集成测试，sp_platform 用于原生运行包烟测。未操作既有业务库。实际 Maven 命令：

```powershell
$env:JAVA_HOME='E:\ClassAegis\.tools\jdk25\jdk-25.0.5+8'
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:13316/sp_test?serverTimezone=UTC'
& 'E:\ClassAegis\.tools\apache-maven-3.9.9\bin\mvn.cmd' -o -B -ntp `
  -s 'E:\ClassAegis\.tools\maven-proxy-settings.xml' `
  '-Dmaven.repo.local=E:\ClassAegis\.tools\m2' `
  '-DargLine=-Djava.io.tmpdir=E:/ClassAegis/.tools/test-temp -XX:+EnableDynamicAgentLoading' `
  verify *> E:\ClassAegis\.tools\platform-verify.log
```

23:07:16 构建成功。13 项单元测试、20 项真实 MySQL 集成测试通过；0 失败、0 错误，1 项 EMQX 测试因无 Docker 跳过。整个 CampusIntegrationIT 使用 lean，验证无 RedisConnectionFactory，连接池上限 8；设备／指令、事务、重复回执、云契约与恢复仍通过。新增测试确保关闭云功能时后台 tick 不查询数据库、关闭指标缓存时不访问 Redis provider。

```powershell
$env:GOCACHE='E:\ClassAegis\.tools\go-cache'
$env:SP_CONTRACT_VECTORS='E:\ClassAegis\classaegis-server\server\target\go-vectors.json'
cd E:\ClassAegis\classaegis-service
go test ./internal/core -run TestSPJavaSignatureContract -count=1 -v
```

真实 Go Core 验证签名向量通过，日志 `.tools/platform-go-vectors.log`。未修改设备协议或命名空间。本轮未再次执行真实 Core/Ability MQTT 动作；此前结果保留在 communication-verification.md，不能将前一构建的吞吐数据当成本轮 lean 模式压测。

## 运行包与脚本

实际通过脚本组装运行目录／ZIP／SHA256SUMS；最终包路径及哈希见生成 JSON，不手写二进制。PowerShell 5.1、PowerShell 7 与 Git Bash 分别验证初始化，四个文件均解码为独立 32 字节随机值。重复初始化拒绝覆盖，master.key 哈希不变。所有 PowerShell 脚本通过解析；三个 Bash 脚本分别通过 bash -n。Git Bash 的 sha256sum -c 校验通过；不把它解释为 Linux 内核或 systemd 验证。

实际检查发现并修复 SHA256SUMS 的 Windows CRLF 导致 Linux 工具将 CR 当成文件名的问题；清单及 shell／unit 现在固定 LF。PowerShell 5.1 中默认参数读取 PSScriptRoot 失败，已改为脚本体内解析默认目录，并实际用 5.1 完成初始化和启动。首次原生启动忘记设置 JAVA_HOME 而取到系统 Java 17，失败日志保留；脚本现在提前验证 Java 25，系统默认 Java 没有修改。

原生环境文件按字面量解析，不 source／eval。打包脚本使用显式允许的模板文件，不复制本机 server.env 或密钥；部署 init 需要单独运行。原生启动默认只绑定环回，生产对外通过 TLS 入口。已用系统 Java 17 实际检查提前拒绝，日志为 `.tools/platform-java17-rejected.log`。

## Windows 原生烟测与占用

实际 Java JAR 与最终包 JAR 一致。使用 Windows PowerShell 5.1 启动 bin/run.ps1，Java 25，lean profile，独立 MySQL，HTTP 127.0.0.1:18093；关闭 MQTT 和云，不运行 Redis。Git Bash 入口先执行 --init-admin 并在完成学校／管理员与 Flyway V1/V2 后优雅退出；随后 Windows 原生入口常驻运行。

HTTP 烟测确认健康 UP、管理员登录、生成激活码、设备激活、创建 DEVICE_INFO 指令、HTTP 补拉同一 msgId、审计查询与云状态查询。此场景未连接受控设备，指令持久化等待后续执行，不能写成设备动作 SUCCESS。另在专用 sp_platform_win schema 中用 Windows PowerShell 5.1 入口传入 --init-admin 与应用参数，完成两次迁移／管理员创建后优雅退出，日志 `.tools/platform-windows-admin.log`；启动参数不会误绑定为运行目录。

烟测后的 30.213 秒、15 次两秒采样观察：Java 工作集 254.23..265.60 MiB，私有内存最高 331.20 MiB，CPU 累计 390.625ms（约单核 1.29%）。这不是严格性能基准，不包含 MySQL、EMQX、HTTPS 入口，也没有活跃 MQTT／云连接，不能推导 Linux 或生产全栈的常驻占用。

原始无密钥采样与烟测结果为 `.tools/platform-runtime-results.json`，采样脚本 `.tools/verify-platform-runtime.ps1`，5.1 启动日志 `.tools/platform-native-pwsh51-fixed.*.log`，管理员初始化日志 `.tools/platform-bash-admin.log`。先前脚本读正在写的日志失败，改为共享读取后完成烟测和采样，失败前的测试任务保留在专用 sp_platform 中。

结果汇集命令：

```powershell
cd E:\ClassAegis\classaegis-server\server
.\scripts\collect-platform-verification.ps1 `
  -RuntimeResults E:\ClassAegis\.tools\platform-runtime-results.json `
  -RuntimeDirectory E:\ClassAegis\classaegis-server\server\target\runtime
```

机器可读结果见 platform-verification-results.json。运行包生成命令为 `./scripts/package-runtime.ps1`，输出 target/runtime 和 target/runtime.zip，包含完整平台部署说明，不包含部署配置值或密钥。

## 尚未执行

当前 Windows 没有已安装 WSL Linux 或 Docker，因此 Linux 原生安装、systemd unit 解析／启动／停止、容器全栈启动、真实 EMQX TLS／ACL／持久会话、本轮 Linux 资源测量均未验收。尝试用 Git Bash 在独立 fixture 运行 Linux 容器初始化脚本时，mkdir -m 设置 secrets/tls 权限遭到 Windows 拒绝，停止在证书生成前；没有削弱 Linux 权限要求来绕过，日志 `.tools/platform-compose-init.log`。CI 工作流仅已加入仓库，未推送运行。ARM 等其他 CPU 架构未验收。Windows 原生服务宿主、开机自动运行尚未交付。

不通过更换 SQLite、内存队列、关闭审计或关闭鉴权节省资源；现有持久化和幂等边界保持。Linux“全量”指现有首期后端能力，管理页面／文件分发／计划任务／升级仍属后续范围。

收尾已核对父子进程和可执行路径，停止本轮原生 SP，启动器随其退出；专用 MySQL 经 mysqladmin 正常关闭，四个相关进程均已退出。未停止或修改用户安装的 ClassAegisService。Compose、CI 与两个应用 YAML 另由工作区已有 SnakeYAML 2.6 实际解析通过；语法检查不能替代 Compose 或 CI 执行。
## 部署包复验

使用 `server/scripts/package-runtime.ps1` 从包含 V16 迁移和控制台的 JAR 生成原生及 Compose ZIP。Windows 原生 ZIP 解压后，在 PowerShell 7 使用包内 `bin/init.ps1`、`bin/run.ps1 --init-admin` 和 `bin/run.ps1` 连接独立 MySQL 8.4 库。验证 Flyway V16、健康接口、HTML 和 JS、管理员登录、设备激活、签名任务落库与 HTTP 补拉。测试进程和临时数据库已回收。

当前验收机缺少 Docker 和 Linux 实例。Compose 全栈启动、Caddy HTTPS 和 EMQX TLS 登录仍需 Linux 环境验收。Linux CI 已加入实际启动、加载控制台及登录检查，本地未执行该工作流。
