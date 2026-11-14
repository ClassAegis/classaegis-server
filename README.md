# OneClassMesh 内网服务端 · 壹课集控(oneclassmesh-server)

内网服务端 + Web 管理台 + 部署编排。规划与协议见总览仓 [oneclassmesh](https://github.com/oneclassmesh) / [oneclassmesh-docs](https://github.com/oneclassmesh/oneclassmesh-docs)。

## 目录

| 目录 | 内容 | 状态 |
|---|---|---|
| `server/` | Spring Boot 3 服务端(M0 编码中) | 🚧 |
| `web/` | Vue 3 + Element Plus 管理台(M0 编码中) | 🚧 |
| `deploy/` | docker-compose(EMQX/MySQL/Redis)+ EMQX ACL | ✅ v0.1 |

## 本地开发快速开始(M0 目标)

```bash
# 1. 起中间件(需 Docker)
cd deploy && docker compose up -d

# 2. 起服务端(需 JDK 17 + Maven 3.9+)
mvn -f server/pom.xml spring-boot:run

# 3. 起管理台
cd web && npm i && npm run dev
```

环境依赖:JDK 17+、Maven 3.9+、Docker、Node 20+。环境未就绪项见总览仓 PLAN.md §7 M0。


## 许可证与社区规则

本项目原创代码与文档采用 [AGPL-3.0-only](LICENSE)。第三方材料保留原许可。参见 [安全策略](SECURITY.md)、[贡献指南](CONTRIBUTING.md) 和 [行为准则](CODE_OF_CONDUCT.md)。
