# server/ — 校园 SP 服务端

33—44扩展能力的服务端接口与控制台已加入，使用V5/V6迁移；范围、设备能力声明、请求重试、素材和密钥边界见[扩展接口](docs/feature-extensions-api.md)，实际命令和结果见[本轮验证](../web/docs/feature-extensions-verification-2026-11-15.md)。这些扩展的终端执行器仍需客户端实现与联调。

M0 编码任务(见总览仓 PLAN.md §7 M0):

1. Maven 工程骨架(pom.xml、application.yml、启动类)
2. Flyway 业务与持久队列表（原始十表规划已扩展，见迁移）
3. 登录 JWT + 设备激活接口
4. MQTT 网关(下发/回执)+ 指令 API + 离线拉取接口
5. WebSocket 实时推送

以上为原始 M0 任务来源。首期实现现已加入本目录；当前接口和部署说明分别见 [docs/api.md](docs/api.md)、[docs/operations.md](docs/operations.md)，实际验证状态见 [docs/verification.md](docs/verification.md)。云协议使用 cloud 仓 `cloud-sp-integration-v0.2.md`，设备协议仍为 0.1。

通信优化版本使用 Java 25、Spring Boot 4.1.2、MyBatis-Plus 3.5.18 和 Jackson 3。提交后立即唤醒有界异步 MQTT 投递，云端使用独立拉取／ACK／上传通道及可协商的出站 WSS 通知。选择理由与边界见 [架构决定](docs/adr-001-realtime-communication.md)，性能与升级验证另见 [通信验证](docs/communication-verification.md)。

Windows／Linux 共用 JAR，提供原生运行包、Linux systemd 和可选容器编排。默认 lean 运行配置省去 Redis 快照缓存，保留全部现有业务；平台部署步骤、资源边界和未验证项见 [双平台部署](docs/platform-deployment.md)。

已加入场地资产、周期控制、多作息课表、健康异常和校内加密备份首版，新增V4迁移及独立备份工作器；接口、配置、离线空库恢复步骤见 [运维模块](docs/operations-reference.md)。服务端与控制台真实数据接入，终端动作及巡视媒体的未测边界见 [本批验收](../web/docs/operations-verification-2026-11-14.md)。

## 设备端 SP 接口契约

Core 只在配置了对应 URL 时调用这些接口，设备命令本身仍通过 MQTT 下发。

### 离线指令

`GET /api/v1/devices/{sn}/pending-commands?afterSeq=0&limit=100`

请求头：`Authorization: Bearer <mqttToken>`。

响应：

```json
{
  "commands": [
    {"seq":42,"command":{"msgId":"uuid","type":"DEVICE_INFO","payload":{},"ts":1762500000000,"sig":"..."}}
  ],
  "nextSeq":42,
  "pendingCount":0
}
```

Core 配置的 `pending_commands_url` 必须包含字面量 `{sn}`，启动后会将其替换为
URL 编码后的设备序列号。`seq` 按设备单调递增。Core 将命令交给 Dispatcher 后保存 `pendingSeq`，服务端
应保留未确认命令直到收到对应回执。

### 激活

`POST /api/v1/devices/activate`

```json
{"schoolCode":"school-a","sn":"PC-001","activationCode":"一次性激活码","protocolVersion":"0.1","agentVersion":"0.1.0"}
```

成功响应必须返回 `deviceSecret` 和 `mqttToken`。激活码必须一次性核销，重复使用返回 `E_AUTH_FAILED`。

### 版本协商

`GET /api/v1/agent/version?protocolVersion=0.1&agentVersion=0.1.0`

响应：

```json
{"protocolVersion":"0.1","minAgentVersion":"0.1.0","latestVersion":"0.1.0","required":false,"capabilities":[]}
```

不兼容时返回 HTTP 409 和 `E_VERSION_UNSUPPORTED`；需要升级时设置 `required=true` 并提供 `upgradeUrl`。

### 密钥轮换

`POST /api/v1/devices/{sn}/credentials/rotate`，使用当前 `mqttToken` Bearer 认证。
响应返回新的 `deviceSecret`、`mqttToken` 和可选 `expiresAt`。服务端应保留旧令牌短暂重试窗口并记录审计。
