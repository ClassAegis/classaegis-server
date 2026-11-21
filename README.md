# ClassAegis 内网服务端 · 课佑集控(classaegis-server)

内网服务端 + Web 管理台 + 部署编排。规划见 [ClassAegis 总览](../classaegis/PLAN.md)，设备通信见 [ClassAegis 协议](../classaegis-docs/protocol/classaegis-protocol-v0.1.md)。

## 目录

| 目录 | 内容 | 状态 |
|---|---|---|
| `server/` | Java 25 / Spring Boot 4.1.2 校园 SP：设备、指令、审计和可选云适配 | 首期与通信优化实现，分别见 server/docs/verification.md、communication-verification.md |
| `web/` | Vue 3 + Element Plus 管理台 | 随 JAR 交付 |
| `deploy/` | Linux Compose 和 Windows／Linux 原生运行模板 | 见双平台部署 |

## 开始使用

在已安装 Docker Engine、Compose v2、OpenSSL 和 Java keytool 的 Linux 服务器上，从本仓库根目录执行：

```bash
bash deploy/install.sh school-a sp.school.example
```

使用 Compose ZIP 时，在解压目录执行 `bash install.sh school-a sp.school.example`。启动后使用脚本输出的地址和初始化密码文件登录。[部署指南](deploy/README-compose.md)

### 本地构建

```powershell
cd web
npm ci
npm run build
cd ..
cd server
.\mvnw.cmd -B -ntp verify
./scripts/package-runtime.ps1
./scripts/package-runtime.ps1 -Layout Compose -OutputDirectory ./target/linux-compose
```

构建需要 JDK 25，Maven 由官方 Wrapper 下载。首次启动需初始化密钥、数据库和管理员；完整命令见 [部署与联调](server/docs/operations.md)，接口见 [API](server/docs/api.md)。云通信默认关闭，未连接云端时校内继续工作。

保留现有 Spring Boot 架构，Windows／Linux 使用相同 JAR。原生脚本、Linux systemd、可选 Redis 及资源边界见 [双平台部署](server/docs/platform-deployment.md)；运行包通过 `server/scripts/package-runtime.ps1` 从真实构建产物生成。


## 许可证与社区规则

本项目原创代码与文档采用 [AGPL-3.0-only](LICENSE)。第三方材料保留原许可。参见 [安全策略](SECURITY.md)、[贡献指南](CONTRIBUTING.md) 和 [行为准则](CODE_OF_CONDUCT.md)。
