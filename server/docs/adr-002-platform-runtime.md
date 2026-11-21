# ADR 002：双平台部署与小规格运行

日期：2026-11-12。状态：实现，Linux 实机验收待完成。

用户要求保留现有 Spring Boot 架构，同时支持 Windows 与 Linux；Linux 保留现有全部后端功能，优先控制常驻占用；Windows 可在部署便利性上让步。

两个平台共用 Java 25 JAR、MySQL/Flyway 和协议实现，不创建分叉的业务后端。Linux 提供 systemd 与容器编排；Windows 提供 PowerShell 原生运行，EMQX 由校内 Linux 主机或 Linux 容器承载。暂不交付原生 Windows Service 宿主。受控设备上执行的系统能力由 Go Ability 决定，SP 所在操作系统不改变指令契约。

增加可选 lean profile，关闭 Redis 快照缓存和对应客户端，设备状态事实仍在 MySQL。连接池和投递并发有界；云功能关闭时后台入口不再先查绑定记录。运行脚本默认 512MiB 堆上限，日志滚动；systemd 和容器设置独立的进程内存边界。这些是配置初值，不能由堆大小推导整机最低内存或容量。

通过 Maven 实际构建并由打包脚本生成跨平台运行目录、ZIP 和 SHA256SUMS。脚本按显式文件清单复制模板，避免把配置／密钥装进发布包；Linux 脚本及校验清单固定 LF。配置按字面量解析，不执行 shell 内容；密钥分别随机生成并拒绝覆盖。

Windows / Linux CI 矩阵作为后续持续验证入口。当前主机只有 Windows 与 Git Bash，没有可用 WSL Linux 或 Docker，不把 Bash 语法检查解释为 Linux 上线验收。实际测试记录见 platform-verification.md；操作见 platform-deployment.md。
