# 第一批校内业务：通知、配置对账、诊断

2026-11-13。基于现有 Java SP、MySQL、Go Core/Ability 自行实现，没有复制第三方源码。首轮先实现服务端与设备客户端；后续已接入通知中心、设备配置与诊断中心控制台页面，验收见 ../../web/docs/campus-console-verification.md。

## 接入和权限

- Flyway V3__campus_operations.sql 新建业务表，不改写 V1/V2；不新增运行服务。
- 管理端沿用 JWT：ADMIN/OPERATOR 可写，AUDITOR 只读。
- 设备路径为 /api/v1/device-channel/{sn}/...，使用该 SN 的 mqttToken。设备令牌不能访问管理接口，管理员 JWT 不能用作设备凭据。
- 新增 JSON 写入入口最大 1MiB，覆盖 Content-Length 和分块请求；诊断原文最大 256KiB UTF-8。
- 通知正文、设备配置和诊断原文留校；云连接关闭不影响校内接口。

## 通知中心

POST /api/v1/notifications：

```json
{
  "requestId": "a645f783-095c-484f-91b4-c49db8309811",
  "deviceIds": ["设备 UUID"],
  "title": "课间提醒",
  "body": "请检查教室设备。",
  "priority": "NORMAL",
  "mode": "normal",
  "ttlSeconds": 30,
  "expiresAt": 1794643200000,
  "confirmQuietHours": false
}
```

示例时间需替换为当前时间之后、24 小时以内的 epoch 毫秒。

- 每次 1..100 台设备，要求已通过心跳声明 SEND_MESSAGE。
- title 为 1..120 个 Unicode 字符，body 为 1..4000，禁止 NUL；内容按纯文本处理。
- priority 为 NORMAL/IMPORTANT/URGENT，保存到通知及签名载荷；本批不抢占正在显示的大屏窗口。
- mode 为 toast/normal/marquee/typewriter/blink/fullscreen；ttlSeconds 为 1..300。
- 相同 requestId、相同内容返回首次通知；不同内容返回 409，不重复创建任务。
- 与 CommandService 同事务保存逐设备目标；提交后 MQTT/HTTP 补拉复用同一签名消息。
- 静默时段返回 E_QUIET_HOURS；操作人明确确认后添加 confirmQuietHours=true 再发。客户端再次检查缓存的静默策略。
- 客户端消费前检查 expiresAt；过期消息不显示，不在过期重连后补播。
- 人工重发创建新 requestId、新通知和 msgId。通用任务重发接口拒绝通知任务，防止新任务失去通知关联。

GET /api/v1/notifications?offset=0&limit=50 返回摘要；GET /api/v1/notifications/{id} 返回通知、逐设备投递、事件历史。limit 最大 100。

command_status 表示指令执行，state 表示通知生命周期。Broker PUBACK、指令 SUCCESS、DISPLAYED 均不等于人工已阅。

### 模板

GET /api/v1/notification-templates；PUT /api/v1/notification-templates/{id}：

```json
{"name":"课间提醒","revision":0,"content":{"title":"提醒","body":"检查设备","priority":"NORMAL","mode":"normal","ttlSeconds":30}}
```

创建时 revision=0；更新须提交当前 revision，成功返回新 revision，冲突返回 409。模板不会自动发送。

### 设备事件

POST /api/v1/device-channel/{sn}/notification-events：

```json
{"events":[{"eventId":"3cc15ee9-b84d-4baa-8b11-7d39cc491f44","msgId":"原始目标 msgId","state":"ACKNOWLEDGED","ts":1794560000000}]}
```

- 每批 1..100 项，整批原子接受，任一项无效或目标不属于设备则整批回滚。
- 返回 accepted 事件 UUID 数组；重试保留 eventId、原始内容。相同身份不同内容返回 409。
- 状态：RECEIVED/SUBMITTED/DISPLAYED/ACKNOWLEDGED/DISMISSED/EXPIRED/CLOSED/FAILED。
- 重复事件不重复落库；乱序事件保留历史，状态按阶段前进，终态不回退。
- Core 执行前持久化 RECEIVED；Ability 观察实际渲染和交互后记录 DISPLAYED/ACKNOWLEDGED 等。Toast 仅记 SUBMITTED。
- 本批为文字通知；语音录制/播报不在本通知接口内。

## 批量配置与版本对账

POST /api/v1/device-configurations/preview：

```json
{"deviceIds":["设备 UUID"],"patch":{"audio":{"volume":65,"muted":false},"notifications":{"defaultMode":"normal","ttlSeconds":30,"timeZone":"Asia/Shanghai","quietHours":[{"start":"08:00","end":"08:45"}]}}}
```

只支持 audio、notifications 两个章节。patch 合并所选字段，未选择字段保留；quietHours 数组整体替换，空数组清空时段。支持跨午夜，区间包含开始、不包含结束。

返回 previewId、expiresAt、每设备 before/after/revision/changed。预览不修改配置。

POST /api/v1/device-configurations/previews/{previewId}/apply 不需要请求体：

- 预览有效十分钟，仅创建者可提交。
- 按设备 ID 排序锁定，核验整批版本后保存；任一冲突返回 409、整批回滚。
- 内容未变化不增加版本；同一已成功 previewId 重试返回首次结果。
- 重启、关机和任意脚本不能存入期望配置。

GET /api/v1/device-configurations?offset=0&limit=50、GET /api/v1/device-configurations/{deviceId} 返回 desired/revision、observed/appliedRevision、lastSyncAt、error、state：PENDING 待应用，APPLIED 已确认且受控字段实测一致，DRIFTED 实测偏离，FAILED 最近应用/观察失败。

设备 POST /api/v1/device-channel/{sn}/configuration/sync：

```json
{"appliedRevision":1,"observed":{"audio":{"volume":65,"muted":false}},"ts":1794560000000}
```

失败可附加 error，最长 256 字符；成功省略。返回 revision、desired、serverTime。不能确认未来版本，旧版本/旧时间不回退已应用状态。

Core 每十五秒同步，调用本机 Ability 的 CONFIGURATION_APPLY/CONFIGURATION_STATUS。版本及通知策略落盘；Windows 通过 Core Audio 读取实测音量/静音。已配置音频字段发生偏差时重新设置，未配置字段不控制。云断开不影响校内同步；SP 暂时不可达时设备保留缓存策略。

## 诊断中心

- POST /api/v1/diagnostics/devices/{deviceId}/requests：返回 requestId/taskId/expiresAt。
- 设备须声明 DIAGNOSTICS_COLLECT；每设备每分钟最多一次，采集指令十分钟有效。
- GET /api/v1/diagnostics/reports?deviceId=&offset=0&limit=50
- GET /api/v1/diagnostics/reports/{reportId}
- GET /api/v1/diagnostics/requests?deviceId=&offset=0&limit=50：持久化采集请求，包含 id/device_id/task_id、设备 name/sn、command_status/error、expires_at、report_id（尚未收到或已清理则为 null）；分页上限 100，仅当前学校。AUDITOR 可读。
- 配置列表新增 name/sn/online，诊断报告列表新增 name/sn，便于控制台分页显示设备身份，原字段保留。

设备 POST /api/v1/device-channel/{sn}/diagnostic-reports：

```json
{"reportId":"报告 UUID","requestId":"采集请求 UUID","summary":"连接诊断","report":"脱敏诊断文本"}
```

报告必须属于当前学校和设备的采集请求，每请求仅一份；身份与内容相同可恢复重试，身份冲突返回 409。原文最大 256KiB UTF-8，摘要最多 256 字符。已采集报告允许在请求有效期后七天内补传。

Core 收集版本、能力、MQTT 状态、自身运行指标、Ability 状态、回执积压、配置状态、可获取的磁盘剩余空间，以及 core/ability 日志尾部各 48KiB。不扫描用户文件，不上传配置文件。客户端和 SP 均隐藏常见 Authorization/Cookie/token/password/secret 字段。

默认留校十四天，原文预算 64MiB，超额删除最旧报告；配置 sp.diagnostics.retention-days、sp.diagnostics.max-stored-bytes。DIAGNOSTICS_COLLECT 仅由诊断请求服务创建，通用命令提示改用诊断 API，云命令拒绝此类型。

## 客户端启用与故障恢复

同时更新 Core 和 Ability，在设备 TOML 的 [agent] 配置：

```toml
campus_url = "https://sp.school.local/api/v1/device-channel/{sn}"
```

正式地址必须 HTTPS，localhost/127.0.0.1 可使用 HTTP 测试；空字符串关闭。设备请求不跟随重定向。沿用 mqttToken，不新增默认密码。

Core、Ability 必须使用相同数据目录。新增文件位于 %ProgramData%/ClassAegis/campus（ProgramData 缺省时使用当前数据目录）：

- configuration.json：Ability 已应用配置和版本；sync.json：Core 恢复点。
- events/、reports/：每项独立文件，每类最多 1000 项；队列满报错，保留旧项。
- review/：损坏或永久拒绝项原文留存并记录日志；网络、401/403、408、429、5xx 保留待重试。
- diagnostics/：稳定采集快照，同请求不重新采集，十四天后清理。

写入使用同目录临时文件、Sync、rename，仅收到匹配确认后删除待传项。磁盘写入失败会返回或记录错误，不承诺任意崩溃下桌面动作恰好一次。

实际命令、结果和未验证项目见 campus-verification.md、campus-verification-results.json。跨语言联调使用真实 Java HTTP/MySQL、Go Core/Ability，替换桌面渲染和音频硬件；不等于真实 Windows 桌面和 EMQX 验收。
