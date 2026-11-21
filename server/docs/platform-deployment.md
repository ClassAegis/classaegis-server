# Windows / Linux 部署与资源边界

Java 25 / Spring Boot 4 的同一 JAR 包含校园 SP 与 Web 控制台。Linux 可用 Compose 运行整套依赖，Windows 可原生运行 SP 并连接校内 MySQL 和 EMQX。功能联调状态见控制台功能覆盖记录。

| 项目 | Linux | Windows |
|---|---|---|
| SP 业务代码／数据库迁移 | 同一 JAR 与 Flyway | 同一 JAR 与 Flyway |
| 原生进程管理 | systemd 专用账号、失败重启、优雅停止、日志与内存边界 | PowerShell 前台运行；本轮未提供原生 Windows Service 安装器 |
| 全机部署 | Linux 容器编排，或 JAR + 本地 MySQL／EMQX／TLS 入口 | JAR + MySQL；EMQX 使用校内 Linux 主机或 Linux 容器 |
| 轻占用配置 | lean；业务完整，Redis 快照缓存可省略 | 同一 lean 配置 |
| CPU 架构 | 当前验证机器为 x64；其他架构需相应 Java／数据库／Broker 镜像再验收 | 当前为 x64；其他架构未验证 |

Windows 可以省略本机一键服务托管和本机 Broker，但不会静默关闭核心鉴权、审计、持久化、重试或云适配。Broker 位于另一台校内机器时仍须 TLS 与设备 topic ACL；不要用无认证 Broker 代替生产依赖。

## 资源配置

`lean` 是可选 Spring profile，两平台通用。关闭 Redis 自动配置、连接及指标待写缓存，MySQL 保留设备指标／状态事实；SQL 连接池默认为最大 8、空闲 1，投递并发 16。`SP_DB_POOL_SIZE`、`SP_DB_MIN_IDLE`、`SP_DISPATCH_MAX_INFLIGHT` 可按压测调整。未启用的云通道不再周期性读取 cloud_binding。

原生启动脚本默认 `-Xms64m -Xmx512m -XX:MaxDirectMemorySize=96m -XX:ReservedCodeCacheSize=96m`；`SP_HEAP_MB` 可设置 128..8192。512MiB 是 Java 堆上限，实际进程还包括元空间、线程、直接内存等；不等于进程 RSS，也不包含 MySQL／EMQX／TLS 入口。systemd 默认 `MemoryHigh=768M`、`MemoryMax=1G`，容器 SP 默认 1GiB 边界；提高堆时同步调整边界。全栈最低配置和低负载 RSS 尚未实测，不给出虚构的内存承诺。

lean 的应用文件日志滚动为单文件 10MB、历史 7 天、总上限 100MB；原生 systemd 同时写 journal，journal 保留策略由系统设置。数据库审计、回执与任务不随日志轮转删除，仍需独立保留／归档策略。减少数据库连接与并发可能影响吞吐，不能把轻占用配置直接视为上一轮性能结果。

## 生成运行包

在 Windows PowerShell 7 或 Linux PowerShell 7 中执行，构建需要 JDK 25；运行机器只需要 Java 25 运行时。使用 Wrapper 生成 JAR，再用脚本组装运行目录／ZIP／SHA256SUMS，不手工复制不明版本二进制。

```powershell
cd server
# 先在 web/ 执行 npm ci 和 npm run build，再从 server/ 构建
# Windows 使用 ./mvnw.cmd -B -ntp verify
# Linux 使用 bash ./mvnw -B -ntp verify
./scripts/package-runtime.ps1
./scripts/package-runtime.ps1 -Layout Compose -OutputDirectory ./target/linux-compose
```

输出 `target/runtime/` 和 `target/runtime.zip`。JAR 两平台共用；包不捆绑 JRE 或数据库。脚本拒绝覆盖已有输出目录；再次打包显式指定新的 `-OutputDirectory`。包内没有部署密钥。Linux ZIP 解压后执行 `chmod +x bin/*.sh`，执行 `sha256sum -c SHA256SUMS` 检查内容。

## Linux 原生部署

准备 Java 25、OpenSSL、Bash 4.3+、MySQL 8.4 空 schema／专用账号、带认证与 topic ACL 的 EMQX 以及 HTTPS 入口。原生依赖由运维安装，脚本不修改全机软件源或防火墙。可参照 deploy/emqx/sp.conf.template 配置认证回调；原生安装必须将 URL 和证书路径改为实际地址，不沿用容器 DNS 名 server。

```bash
sudo useradd --system --home-dir /opt/classaegis-sp --shell /usr/sbin/nologin classaegis
sudo install -d -o classaegis -g classaegis /opt/classaegis-sp
# 将运行包解压到该目录并 chown -R classaegis:classaegis /opt/classaegis-sp
cd /opt/classaegis-sp
sudo chmod +x bin/*.sh
sudo -u classaegis bash bin/init.sh
```

编辑 `config/server.env`，设置学校、数据库凭据、MQTT 地址和信任库；文件每行字面量 `KEY=value`，不加引号、不写 shell 替换或行尾注释。初始化命令采用 umask 077，密钥和配置只允许运行账号访问。`JAVA_HOME` 为外部环境变量，不写入该配置文件。证书验证保持开启；把 CA 导入 PKCS12 后将地址和密码写入配置。

```bash
sudo -u classaegis env JAVA_HOME=/opt/classaegis-java bash bin/run.sh --init-admin --server.port=0 --sp.admin-username=admin --sp.admin-password-file=secrets/admin-initial.password
sudo install -m 0644 systemd/classaegis-sp.service /etc/systemd/system/classaegis-sp.service
sudo systemctl daemon-reload
sudo systemctl enable --now classaegis-sp
sudo journalctl -u classaegis-sp -f
```

`/opt/classaegis-java` 应为实际 Java 25 安装目录或运维维护的链接；使用其他路径时修改 unit。默认只绑定 `127.0.0.1:8080`，HTTPS 入口在同机转发；远程 Broker 的内部认证回调需要受限的校内监听和防火墙，只允许 Broker 地址访问。初始管理员命令成功后退出，不再次传入日常服务。

升级时先停止服务、备份数据库和独立密钥，更换并核对 JAR，再启动；Flyway 启动时迁移。不要直接覆盖 secrets 或 server.env；数据库迁移后不能假定换回旧 JAR 就能回滚。

## Linux 容器全栈

解压 `linux-compose.zip` 后，在解压目录执行下列命令。主机需 Docker Engine、Compose v2、OpenSSL 和 Java keytool。源码目录使用相同编排时，将构建好的 JAR 复制为 `deploy/server.jar`。

```bash
sha256sum -c SHA256SUMS
bash init-deployment.sh school-a sp.school.example
docker compose config --quiet
docker compose build server
docker compose up --wait mysql
docker compose run --rm --no-deps server --init-admin --server.port=0 --sp.admin-username=admin --sp.admin-password-file=/app/secrets/admin-initial.password
docker compose up --wait
docker compose ps
```

初始化默认 lean。若需要 Redis 快照缓存，在 `.env` 设置 `SP_RUNTIME_PROFILE=default`，然后 `docker compose --profile cache up -d`。SP 内存边界可用 `SP_CONTAINER_MEMORY` 调整；JVM 参数通过 `SP_JAVA_TOOL_OPTIONS` 调整。初始化生成随机独立密钥、密码及校园 CA，拒绝覆盖；CA 私钥不挂到 Broker／HTTPS 入口。Linux host secrets 父目录 0700、.env 0600；只读挂载文件允许容器专用 UID 读取。

Windows 的 Docker Desktop Linux 容器可以使用已有 init-deployment.ps1，但会额外占用虚拟机资源。当前机器没有 Docker，以上编排与 systemd 实机启动尚未验收。

## Windows 原生运行

解压到例如 `C:\ClassAegis-SP`，安装 Java 25、准备 MySQL 和校内受认证 Broker。支持 Windows PowerShell 5.1／PowerShell 7 的原生脚本；构建打包使用 PowerShell 7。

```powershell
cd C:\ClassAegis-SP
.\bin\init.ps1
# 编辑 config/server.env，配置 DB、学校和 MQTT TLS。
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-25'
.\bin\run.ps1 '--init-admin' '--server.port=0' '--sp.admin-username=admin' '--sp.admin-password-file=secrets/admin-initial.password'
.\bin\run.ps1
```

init 为密钥目录与配置文件限制当前账号／SYSTEM ACL，拒绝覆盖现有安装。该入口为前台进程，以 Ctrl+C 关闭；本轮未提供守护／开机自动运行，不建议直接用 sc.exe 将 java.exe 注册为服务。后续添加服务宿主时须覆盖优雅停止、失败恢复、运行账号与密钥 ACL，并单独验收。

若系统策略限制脚本执行，使用组织允许的 PowerShell 运行环境。本机部署包使用 PowerShell 7 验收。

## 验证状态

新增运维模块在Windows/Linux共用业务实现和独立备份工作器，未引入常驻媒体进程；配置与离线恢复步骤见 [运维模块](operations-reference.md)。原生初始化生成独立backup.key；已有实例必须增量配置，不能覆盖原密钥。新增功能的实测记录另见 [本批验收](../../web/docs/operations-verification-2026-11-14.md)。

实际命令和结果记录在 platform-verification.md。Windows 实测不能替代 Linux systemd／容器启动。GitHub Actions 增加 Windows／Linux 构建矩阵，Linux 使用真实 MySQL 并在 Docker 可用时执行现有 EMQX 集成测试；工作流尚未推送运行，不记为通过。Linux 原生路径、权限、资源占用和生产 EMQX TLS 需现场验收。
