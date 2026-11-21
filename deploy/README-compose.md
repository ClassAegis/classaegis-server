# ClassAegis 校园服务端 · Linux 容器部署

服务器需要 Docker Engine、Docker Compose v2、OpenSSL 和 Java keytool。校园内网 DNS 应将实际域名解析到这台服务器，客户端使用 HTTPS 443 和 MQTT TLS 8883。运行时使用包内的服务端 JAR 和控制台。

```bash
bash install.sh school-a sp.school.example
```

把示例学校代码和域名替换成实际值。首次登录使用 `admin` 和 `secrets/admin-initial.password` 文件中的初始化密码。浏览器和终端需信任 `secrets/tls/ca.crt`。终端 MQTT 地址使用同一域名和 8883 端口。

重复执行同一命令会沿用已有数据库、账号和证书。源码检出也可直接执行 `bash deploy/install.sh school-a sp.school.example`，首次由 Docker 构建 JAR。

日常启动执行 `docker compose up --wait`。更新前备份 MySQL、配置和独立密钥，将新版包中的 `server.jar` 与部署模板合入现有目录，检查配置差异后执行 `docker compose up --build --wait`。初始化与回滚细节见包内双平台部署说明。
