# 构建、部署与联调

场地、周期计划、多作息课表、异常及校内备份的新增配置、API和离线恢复步骤见 [运维模块](operations-reference.md)。新部署会生成独立backup.key；已有部署按该页增量配置，禁止重跑初始化覆盖原密钥。

Windows／Linux 原生运行包、Linux systemd 与 lean 配置见 [双平台部署](platform-deployment.md)。Linux 全量业务保留，Windows 使用同一 JAR，Broker 与服务托管的支持范围在该页明确说明。

## 本地构建

JDK 25、PowerShell 7；Wrapper 固定 Maven 3.9.9，首次运行下载依赖。系统默认 Java 不是 25 时，先将 JAVA_HOME 指向 JDK 25。

```powershell
cd E:\ClassAegis\classaegis-server\server
.\mvnw.cmd -B -ntp verify
```

单元测试正常运行。真实数据库测试必须显式提供专用空数据库；测试会删除该数据库内的 SP 业务记录，禁止指向已有部署库。BrokerIntegrationIT 额外要求 Docker；缺失环境时报告跳过。

```powershell
$env:SP_TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/sp_test?serverTimezone=UTC'
$env:SP_TEST_DB_USER='sp_test'
$env:SP_TEST_DB_PASSWORD='<专用测试密码>'
.\mvnw.cmd -B -ntp verify
$env:SP_CONTRACT_VECTORS='E:\ClassAegis\classaegis-server\server\target\go-vectors.json'
cd E:\ClassAegis\classaegis-service
go test ./internal/core -run TestSPJavaSignatureContract -count=1 -v
go build ./...
go vet ./...
```

## 本地启动

```powershell
cd E:\ClassAegis\classaegis-server\server
.\scripts\new-local-secrets.ps1
$env:SP_DB_URL='jdbc:mysql://127.0.0.1:3306/classaegis?serverTimezone=UTC'
$env:SP_DB_USER='classaegis'
$env:SP_DB_PASSWORD='<部署数据库密码>'
$env:SP_SCHOOL_CODE='school-a'
.\mvnw.cmd -B -ntp package
java -jar target/classaegis-server-0.1.0-SNAPSHOT.jar --init-admin --server.port=0 --sp.admin-username=admin --sp.admin-password-file=secrets/admin-initial.password
java -jar target/classaegis-server-0.1.0-SNAPSHOT.jar
```

数据库 schema 必须事先创建，Flyway 管理其内表。首次初始化命令创建学校和管理员后退出；学校代码与已有数据库绑定，修改为另一学校会拒绝启动。初始化账号密码由命令生成的文件提供，不使用默认密码。

设备签名密钥及云凭据使用 AES-256-GCM 加密。master.key、jwt.key、broker.key 为三个独立的 32 字节 Base64 文件。数据库与 master.key 必须配套恢复，主密钥另行备份；JWT key 控制管理端会话，broker key 用于独立 Broker 内部认证。

Redis 未运行时只失去指标缓存，不影响 MySQL 事实数据或校内指令。MQTT 初次不可达也不阻止启动，后台重试。开发使用 NanoMQ 时可将 SP_MQTT_URI 改为 tcp://127.0.0.1:<独立测试端口>；该环境不能作为生产认证／ACL 验收。

指令在事务提交后唤醒投递器，1 秒扫描用于恢复；SP_DISPATCH_MAX_INFLIGHT 默认 64（1..1024），SP_DB_POOL_SIZE 默认 24。按现场数据库容量调节，虚拟线程不能替代数据库连接限流。同一设备同时最多一个未完成 Broker 确认的发送；设备认领后不再自动投递。Redis 快照独立刷新，缓存不可达不占用 MQTT 入站工作线程。

## Docker 部署

```powershell
cd E:\ClassAegis\classaegis-server\deploy
Copy-Item ..\server\target\classaegis-server-0.1.0-SNAPSHOT.jar server.jar
.\init-deployment.ps1 -SchoolCode school-a -ServerDns sp.school.example
docker compose build
docker compose up -d mysql
docker compose run --rm server --init-admin --server.port=0 --sp.admin-username=admin --sp.admin-password-file=/app/secrets/admin-initial.password
docker compose up -d
```

脚本生成密钥、随机数据库及 EMQX 密码、校园 CA 和服务证书、MQTT 信任库与 EMQX 配置，拒绝覆盖既有密钥。首次生成中途失败应保留密钥排查，不要重新生成 master.key 覆盖现有数据。公开 443 和 8883；EMQX Dashboard 只绑定宿主环回。MySQL、Redis 和明文 SP API 不向宿主开放。

Compose 默认 lean，Redis 仅在 `--profile cache` 时启动；需要 Redis 时将 `.env` 的 `SP_RUNTIME_PROFILE=default`。Linux 也可用 `bash init-deployment.sh <school-code> <server-dns>` 初始化，无需 PowerShell。资源限制和密钥权限见双平台部署页。

校园 CA 的 ca.crt 必须安装到设备 HTTP 客户端所用系统信任库，MQTT 配置 ca_file；服务端 MQTT 使用生成的 PKCS12 信任库。不得通过跳过证书校验解决连接问题。CA 私钥留在部署 secrets 根目录，不挂入 EMQX 和 Caddy 的证书目录。

服务证书有效期一年，到期前用保存的校园 CA 续签并重启 Broker/HTTPS 入口。管理初始密码文件仅用于初始化，后续版本会增加密码变更流程；首期可通过明确的账号管理策略创建替代管理员。

## 云配置与恢复

SP_CLOUD_ENABLED 默认 false。启用时设置 SP_CLOUD_BASE_URL（例如 https://cloud.example/api/cloud/v1）、SP_CLOUD_ENROLLMENT_CODE 并重启。注册地址、稳定 installationId、请求身份与加密请求体持久化，不能把同一个已注册数据库直接复制成另一台在线 SP。

云 TLS 默认验证完整证书链和主机名；私有 CA/mTLS 使用 JVM trustStore/keyStore 参数。HTTP 仅允许测试属性显式开启且地址为环回，不适用于部署。

云心跳明确返回 commandsNotifySupported:true 后，SP 才主动建立同一云主机的 WSS 通知连接；SP_CLOUD_NOTIFICATIONS_ENABLED=false 可禁用。WSS 只唤醒 HTTPS 拉取，断开时继续定时轮询。令牌轮换会重建通知连接；通知不绕过拉取退避或命令 ACK。心跳、拉取、ACK 与业务 outbox 各自执行，业务上传仍按队列顺序重放。

OFFLINE 表示暂时故障退避；BLOCKED 表示配置、权限或协议等永久错误，需要排查后调用 retry-control。查看隔离记录并修正原因再人工重试；身份及请求体保持不变，不允许通过生成新 requestId 绕过幂等。

outbox 当前无自动业务保留清理：仅删除云端确认成功的发送记录；本地审计、任务与回执不随之删除。持续积压会增加数据库占用，应监控 queueDepth、oldestCreatedAt、isolatedCount 和数据库磁盘。恢复网络不会自动重发设备已认领任务。

## 验收边界

必须分别记录：Java 构建、真实 MySQL 测试、真实 EMQX 测试、Go 跨语言向量、Core/Ability 安全指令实测、模拟云端测试和真实云端联调。模拟 Broker 或 HTTP 控制器测试不能代替 EMQX 测试；当前无真实云端服务，不能宣称完成真实云端联调。
