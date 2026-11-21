# 校园 SP 原生运行包

Windows 与 Linux 共用 server.jar，保留现有 Spring Boot 架构。Linux systemd 为全量首选部署；Windows 原生运行相同后端，通过校内 Linux Broker 或 Linux 容器提供 EMQX。不要给 java.exe 直接注册 Windows SCM 服务。

入口为 bin/init.sh、bin/run.sh 或 bin/init.ps1、bin/run.ps1。运行需要对应系统的 Java 25；包不捆绑 JRE、MySQL、EMQX、TLS 证书或密钥。完整步骤与验收边界见 docs/platform-deployment.md。

config/server.env 为字面量 KEY=value：不写引号、不使用变量替换、不写行尾注释。脚本不执行该文件。init 生成密钥后必须设置数据库凭据、学校代码与 MQTT TLS 信任库。重复初始化会拒绝覆盖。

默认 lean 配置关闭可选 Redis 快照缓存，数据库仍完整保存状态，其他业务功能不裁剪。默认堆上限 512MiB、连接池 8、投递并发 16；这些是初始配置，不是整机占用或容量承诺。
