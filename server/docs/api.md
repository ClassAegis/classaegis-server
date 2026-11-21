# 校园 SP 首期 API

所有时间为 epoch 毫秒，设备轮换接口的可选 `expiresAt` 为 RFC3339 字符串以兼容现有 Core。错误使用 `{code,message,requestId}`。成功响应直接返回对象，不包额外 data 层。请求及响应带 `X-Ocm-Request-Id`，审计关联同一请求标识。

## 管理端

2026-11-14 新增场地资产、周期指令、多作息课表、健康异常与加密备份API，路径、请求体、状态及恢复工具见 [运维接口说明](operations-reference.md)。日期字段按YYYY-MM-DD返回，不视为epoch时间戳。

2026-11-13 新增通知中心、模板、批量配置预览/提交、版本对账和诊断接口，完整路径与参数见 [campus-operations.md](campus-operations.md)。通知正文、配置和原始诊断留校；新增 JSON 写入请求上限 1MiB。

除登录外使用 `Authorization: Bearer <admin JWT>`。JWT 有效期一小时。角色：ADMIN 可管理凭据和云连接；OPERATOR 可下发和重发；AUDITOR 只读。校园管理台代码位于 `web/`，概览当前使用 30 秒轮询。`/ws` 目前需握手 Authorization 头；浏览器安全票据端点尚未实现，页面不将长期 JWT 放入 URL，也不宣称 WebSocket 已连接。

| 方法与路径 | 权限与输入／输出 |
|---|---|
| POST `/api/v1/auth/login` | `{username,password}` → `{accessToken,expiresAt,role}` |
| POST `/api/v1/admin/users` | ADMIN；`{username,password,role}`；密码 12..72 字符 |
| GET `/api/v1/admin/users` | ADMIN；账号摘要，不返回 password_hash |
| PATCH `/api/v1/admin/users/{id}` | ADMIN；可更新 `displayName`、`role`、`enabled`、`password`；不能禁用当前登录账号 |
| POST `/api/v1/admin/activation-codes` | ADMIN；`{validMinutes:10}`，范围 1..1440 → `{activationCode,expiresAt}`；原码仅本次返回 |
| GET `/api/v1/devices?offset=0&limit=100` | 设备数组；limit 最大 100；无密钥字段 |
| GET `/api/v1/devices?...&q=&online=&groupId=` | 按 SN/名称、在线状态和分组筛选；参数可组合，仍返回设备数组 |
| GET `/api/v1/devices/{id}` | 设备详情，capabilities 为数组、metrics 为对象 |
| GET `/api/v1/dashboard/summary` | 当前学校的设备在线／离线／过期心跳、指令状态和待投递／云积压统计 |
| GET `/api/v1/device-groups` | 分组及设备数量；只读角色可访问 |
| POST `/api/v1/device-groups` | ADMIN/OPERATOR；`{name,parentId?,sort?}` |
| PATCH `/api/v1/device-groups/{id}` | ADMIN/OPERATOR；更新名称、父分组或排序 |
| DELETE `/api/v1/device-groups/{id}` | ADMIN/OPERATOR；有设备或子分组时返回 `E_GROUP_NOT_EMPTY` |
| PUT `/api/v1/device-groups/devices/{deviceId}` | ADMIN/OPERATOR；`{groupId:null}` 可解除设备分组 |
| POST `/api/v1/commands` | ADMIN/OPERATOR；`{deviceIds:[uuid],type,payload,expiresAt}` → `{taskId,targets:[{id,deviceId,msgId,seq}]}` |
| GET `/api/v1/commands?limit=100` | 最近任务数组 |
| GET `/api/v1/commands/{taskId}` | `{task,targets,receipts}`，包括逐设备结果和回执历史 |
| POST `/api/v1/commands/{taskId}/retry` | 仅重发 FAILED/EXPIRED 目标，创建新任务与新 msgId；原任务保留 |
| GET `/api/v1/audit-logs?before=<毫秒>&limit=100` | 时间降序，只读审计记录 |
| GET `/api/v1/admin/cloud/status` | enabled、绑定标识、游标、连接状态、最近成功／错误、积压、最老积压时间、隔离数量；lanes 为各云通道错误码；notifications 含通知连接 state、lastFrameAt、nextConnectAt；不返回凭据 |
| GET `/api/v1/admin/cloud/isolated` | 最近隔离 inbox/outbox 摘要，不返回原始请求体 |
| POST `/api/v1/admin/cloud/retry-control` | 故障排除后恢复云控制重试；保留原注册和轮换请求身份 |
| POST `/api/v1/admin/cloud/outbox/{id}/retry` | 将隔离记录恢复待发送，保留原身份及内容 |
| POST `/api/v1/admin/cloud/inbox/{commandId}/retry` | 重试隔离 ACK；确认前仍禁止投递，过期由云端拒绝 |

指令有效期必须在未来 24 小时内，单任务最多 100 台，按设备分配递增 seq。首期允许：

- 无参数类：DEVICE_INFO、LOCK_SCREEN、UNLOCK_SCREEN、REBOOT、AV_STOP_SCAN、AV_STATUS、AV_DB_INFO、CLEAN_STOP、CLEAN_STATUS、POPUP_STATUS、PROC_USAGE_STATUS、AUDIO_LIST_DEVICES、DISPLAY_LIST、DISPLAY_EDID、DISPLAY_ADAPTERS、CAMERA_LIST。
- SEND_MESSAGE：`{title?,body,mode?,ttlSeconds?}`，body 最多 4000 个 Unicode 字符，title 最多 120；ttlSeconds 为 1..300。业务通知使用通知 API 获得逐设备持久化事件。MESSAGE_STATUS 查询状态，MESSAGE_CLOSE 使用 `{id:原始msgId}`；Toast 不证明人工已阅。
- SET_VOLUME：`{volume:0..100}`。
- AV_SCAN：`{mode:"quick|full|custom",paths?:[],on_detect?:"report|quarantine"}`，custom 必须提供路径。
- CLEAN_SCAN/CLEAN_RUN：`{categories?:[string]}`；POPUP_SET_ENABLED：`{enabled:boolean}`；PROC_USAGE_REPORT：`{durationSeconds:1..300}`。

未知类型明确返回 E_UNSUPPORTED_TYPE。设备能力差异由设备回执说明；首期不启用升级、文件分发及媒体上传指令。

### 资产生命周期

接口前缀为 `/api/v1/ops/asset-lifecycle`。管理员、运维和审计可查询本校资产，管理员和运维可写入。`{id}` 使用设备 ID。尚未登记的设备也可查询，状态为 `IN_USE`，生命周期版本为 `0`。

| 方法与相对路径 | 输入／结果 |
|---|---|
| GET `/` | `q` 搜索设备名称、SN 或资产编号，使用 `offset` 和 `limit` 分页，返回 `{items,total}` |
| GET `/{id}` | 使用 `eventOffset`、`orderOffset` 独立分页，两组共用 `limit`，返回 `{profile,history,workOrders,eventTotal,orderTotal}` |
| PUT `/{id}` | `{revision,purchasedAt,warrantyUntil?,supplier?,cost}`，返回最新资料。日期为 `YYYY-MM-DD`，保修截止不得早于采购日期，金额允许零及至多两位小数 |
| POST `/{id}/events` | `{requestId,revision,type,note}`，`requestId` 为 UUID，说明必填，返回已保存事项 |

登记 `REPAIR` 将在用资产置为维修中，`RETURN` 将维修中资产恢复为在用。`PART` 记录更换配件，`RETIRE` 将资产置为已报废。已报废资产仍可更正采购资料，继续登记事项返回 `E_ASSET_LIFECYCLE_STATE`。同一账号以相同 UUID、内容及版本重试时返回原事项，改变登记内容返回 `E_REQUEST_CONFLICT`。其他过期版本写入返回 `E_REVISION_CONFLICT`。

生命周期版本独立于场地和资产编号的编辑版本。每次资料编辑和事项登记均写入校内审计。采购资料及履历随 V13 加入校内加密备份，恢复使用与生成备份相同的数据库迁移版本。

### 条件自动化、策略版本与资源缓存

以下路径均以 `/api/v1/ops` 开头。管理员、运维可写入，审计角色可查询。

| 方法与路径 | 输入／结果 |
|---|---|
| GET、POST `/automation/rules` | 列表与新建。规则包含 `name,enabled,deviceIds,idleMinutes,delayMinutes,requireNoLesson,respectCalendar,message` |
| PUT `/automation/rules/{id}` | 修改规则，携带当前 `revision` |
| GET `/automation/runs` | 运行记录与锁屏回执，支持 `offset,limit` |
| POST `/automation/runs/{id}/cancel` | 取消提醒或等待中的运行 |
| GET `/extensions/policies/{id}/history` | 当前策略与历史快照，支持 `offset,limit` |
| GET `/extensions/policies/{id}/conflicts` | 同类启用策略的共同设备与配置差异提示 |
| POST `/extensions/policies/{id}/restore` | 携带 `revision,sourceRevision,note`，恢复为待发布的新版本 |
| GET `/resource-cache` | 配额、传输设置、已用逻辑容量和文件列表，支持 `offset,limit` |
| PUT `/resource-cache/settings` | 更新 `revision,quotaMB,maxMbps,concurrency,resume,start,end` |
| POST `/resource-cache/files?name=文件名` | 使用 `application/octet-stream` 上传 1 字节至 32 MiB，服务端校验 SHA-256 并按校去重 |
| GET `/resource-cache/files/{hash}` | 带鉴权下载，支持单段 `Range` 和基于 SHA-256 的 `If-Range` |
| DELETE `/resource-cache/files/{hash}` | 删除文件及分块，下载期间返回 `E_CACHE_BUSY` |
| POST `/resource-cache/files/{hash}/distribute` | 管理员或运维携带 `{deviceIds}` 创建终端缓存任务；任务按设备能力和本校范围校验 |

自动化按最新设备心跳判断空闲，提醒指令收到成功回执后开始计时，到期复查条件后派发锁屏。终端空闲时长由 Windows 活动控制台会话上报。守护授课时须有该教室的有效课表，遵循校历时假日、考试及临时作息日跳过。关机由独立审批流程处理。管理员或运维可在锁屏提交前取消本次运行。

教师通过 `GET /api/v1/ops/automation/teacher/runs` 查看自己获授权教室的提醒或等待记录，通过 `POST /api/v1/ops/automation/teacher/runs/{id}/cancel` 取消本次锁屏。接口按有效教师巡视授权和教室绑定过滤，其他教师返回记录不存在。

V14 为当时的每份策略建立首个可查历史版本。已有策略、历史快照和审批绑定版本仍由原有发布入口处理。同类启用策略有共同设备且配置不同时，发布返回 `E_POLICY_CONFLICT`。恢复后须重新发布，设备实际结果仍通过对应指令回执确认。

下载窗口为 Asia/Shanghai 的 `HH:mm`，支持跨午夜，起止相同表示全天。带宽预算按配置的最大并发均分，每个请求仅加载一个数据库分块。前端支持完整下载，续传客户端可用 HTTP Range。V14–V16 的数据纳入同版本加密备份。

### 报修工单

接口前缀为 `/api/v1/ops/work-orders`。使用校内管理台账号，管理员、运维和审计可查看本校工单及照片。设备二维码链接为 `/?repairDevice=<设备ID>#work-orders`，登录后预选设备，部署时应使用手机可访问的校内地址。

| 方法与相对路径 | 权限与输入／输出 |
|---|---|
| GET `/` | `q` 按工单 ID、标题、设备名称或 SN 搜索，`state` 按状态筛选；支持 `offset` 和 `limit`，返回 `{items,total,counts}`，其中 `counts` 是本校各状态总数 |
| GET `/assignees` | 管理员查询启用的管理员和运维账号 |
| GET `/{id}` | 工单详情、按版本排序的时间线、照片元数据及当前账号可执行的 `allowedTransitions` |
| GET `/{id}/photos/{photoId}` | 返回 `{mime,base64}`，响应禁止缓存 |
| POST `/` | 管理员或运维提交 `{requestId,deviceId,title,description,priority,photos}`，优先级为 `NORMAL` 或 `HIGH`，每张照片使用 `{name,mime,base64}`，无照片时传空数组 |
| POST `/{id}/transitions` | 提交 `{state,revision,note,assigneeId?}`，派单须提供有效接单账号，每次处理须填写说明 |

工单从待派单 `NEW` 进入已派单 `ASSIGNED`、处理中 `IN_PROGRESS`、待回访 `RESOLVED` 和已关闭 `CLOSED`。管理员派单及代处理，接单人可开始处理和提交修复结果，报修人可在待回访时要求重新处理或确认关闭。接单人可将待回访工单重新转为处理中。

`requestId` 使用 UUID。同一账号使用同一标识和相同内容重试时，返回已有工单。内容冲突返回 `E_REQUEST_CONFLICT`，更新版本冲突返回 `E_REVISION_CONFLICT`。每单最多三张 PNG/JPEG，每张至多 220 KiB，本校附件总量达到 100 MiB 后拒绝新增附件。工单、照片和创建事件一次提交，派单、处理及回访均记入校内审计。

管理员可创建 `TEACHER` 角色账号。正式报修二维码打开 `/?portal=teacher&repairDevice=<设备ID>#work-orders`。教师通过 `GET /repair-device/{id}` 获取扫码设备的名称与序列号，可提交报修、查询本人工单与附件、确认关闭或要求重新处理。教师无法查询设备列表与其他教师的工单。角色变更与停用会在下一次受保护 API 请求时生效。

### 校历、课前自检与批量重启

周期计划定义可用 `followCalendar` 控制联动，缺省为启用。节假日跳过，调休使用指定星期，考试与临时作息限制当天自动执行时段。编辑校历后重排已启用计划，课表查询也使用相同日期例外。手动执行普通周期指令仍可立即下发。

| 方法与路径 | 输入／结果 |
|---|---|
| GET `/api/v1/ops/preflight` | 最近的持久化自检记录，支持 `offset`、`limit` |
| POST `/api/v1/ops/preflight` | `{requestId,deviceIds,network,audio,disk,client,diskMin,latencyMax}`，设备可用性来自近期心跳，响应时长、磁盘、音频组件使用设备指令及回执 |
| GET `/api/v1/ops/preflight/{id}` | 逐设备等待、通过、离线、跳过与异常状态 |
| POST `/api/v1/ops/preflight/{id}/work-order` | `{requestId,deviceId}`，为该检查中的离线或异常设备创建报修 |
| GET `/api/v1/ops/batch-approvals` | 审批规则阈值、影响范围、状态和关联指令任务，支持分页 |
| POST `/api/v1/ops/batch-approvals` | `{requestId,action,deviceIds,parameters,reason,expiresHours}`，可申请重启、关机、卸载及扩展策略发布，时限 1–24 小时 |
| POST `/api/v1/ops/batch-approvals/{id}/review` | `{state,note}`，由申请人以外的管理员批准或拒绝，批准后原子创建一次指令任务 |

周期计划动作 `PREFLIGHT` 使用上述自检配置，设备范围来自计划定义，结果可从执行历史打开。自检的响应时长含服务端排队、下发及终端处理。音频检查读取设备状态。终端端到端联调另记。

单次 `REBOOT`、`SOFTWARE_UNINSTALL` 或 `FEATURE_POLICY_APPLY` 达到 `SP_APPROVALS_REBOOT_THRESHOLD` 后须审批，阈值默认为 10 台。`SHUTDOWN` 始终须审批。卸载参数为 `{appId}`，执行前仍检查设备软件清单及允许卸载的维护策略。扩展策略发布参数为 `{policyId,revision}`，服务端从该版本锁定设备范围，版本变更后须重新申请。

周期计划支持 `PLAY_BELL`，参数为 `{loops,wav?}`，遍数范围 1–10。默认使用 Windows 系统铃声。自定义短铃声为 Base64 编码的 8 kHz、16 位单声道 PCM WAV，原文件最多 24 KiB，要求设备声明 `PLAY_BELL_WAV`。计划按校历运行，错过排定时间 30 秒后跳过。SP 向签名载荷写入 `expiresAt`，终端执行前再次检查截止时间。

周期计划也支持 `PLAY_LISTENING` 和 `SHOW_COUNTDOWN`。前者配置 `{assetId,sha256}`，播放启动窗口为 30 秒。后者配置 `{title,date,zone,ttlSeconds}`，终端按指定时区计算日期差，并显示 10–300 秒。两类指令的签名消息均由 SP 补充 `expiresAt`。

| 方法与路径 | 行为 |
|---|---|
| GET `/api/v1/ops/listening-audio` | 查询校内素材元数据 |
| POST `/api/v1/ops/listening-audio?name=...` | 使用 `audio/wav` 上传最长五分钟的 8 kHz、16 位单声道 PCM，按 SHA-256 去重 |
| GET `/api/v1/device-channel/{sn}/listening-audio/{assetId}?messageId=...` | 使用设备令牌下载已分配且未过期的指令所引用的素材 |

## 设备端

第一批控制台已接入通知、模板、批量配置预览／对账、设备诊断；业务 API 详见 [campus-operations.md](campus-operations.md)。其中 `GET /api/v1/diagnostics/requests?deviceId=&offset=0&limit=50` 提供跨刷新可查询的采集进度，读权限为 ADMIN／OPERATOR／AUDITOR，写入仍限 ADMIN／OPERATOR。

保持设备协议 `0.1` 和既有四个端点，具体消息见 server README 原有设备契约。设备 mqttToken 同时用于自身 HTTP Bearer，不能访问管理接口，管理员 JWT 也不能当设备令牌使用。

激活响应含 deviceSecret、mqttToken、protocolVersion 和 agentVersion；Broker 地址仍由 Core 本地配置提供。设备轮换五分钟内重试返回相同响应，旧连接令牌保留五分钟。**首期只轮换连接令牌，deviceSecret 保持稳定**；现有 Core 无双 HMAC 密钥确认协议，完整签名密钥轮换需另立契约。

离线补拉只返回已允许投递、未认领且未过期指令；不因查询删除命令。保留 PENDING/DELIVERED 到收到设备回执或过期。MQTT 与补拉复用同一 wire。

## Broker 内部端点

`POST /internal/mqtt/authenticate`、`POST /internal/mqtt/authorize` 仅由 EMQX 在容器网络中使用，必须携带独立 X-Sp-Broker-Key。公网 HTTPS 入口拒绝 `/internal/*`。

认证输入 `{username,password}`；授权输入 `{username,topic,action}`，action 为 publish/subscribe。设备 username 为 SN，只允许本校自身 cmd/down 订阅和 cmd/up、hb、lwt 发布；服务账号 server 仅访问本校命名空间。所有不匹配规则默认 deny。
## 扩展能力补充（2026-11-15）

33—44的管理与设备接口见[扩展能力API](feature-extensions-api.md)，从控制器生成的[完整路由清单](feature-extensions-routes.json)包含31个管理路由和7个设备路由。校内管理前缀`/api/v1/ops/extensions`，设备前缀`/api/v1/device-channel/{sn}/extensions`。本轮不代表真实Core已实现新增动作。
