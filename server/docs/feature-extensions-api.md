# 扩展能力接口（33—44）

2026-11-15。实现位置：`extensions` 包；Flyway V5、V6。路由由控制器注解生成，完整清单见 [feature-extensions-routes.json](feature-extensions-routes.json)。本契约为校内扩展 v1，不改变现有设备协议0.1。真实 Core 尚未实现这些扩展能力。

## 覆盖范围

| 编号 | 服务端与控制台已提供 | 终端或外部依赖 |
| --- | --- | --- |
| 33 | 教师/学科/设备使用次数、时长、拦截次数按时间查询 | 设备必须上报增量，不能上报累计值冒充增量 |
| 34 | 桌面助手、下课锁屏、独立壁纸策略；校内图片上传选择 | 桌面助手与锁屏执行器 |
| 35 | 退出认证策略、设备申请、管理员/教室授权审批、一次核销 | 宣传/转播客户端根据核销结果执行临时退出 |
| 36 | 点选窗口指令及报告、截图模板、超级拦截期限、白名单、AI阈值 | 窗口采集、截图匹配、弹窗识别 |
| 37 | 已安装/运行清单、合规标识、禁用/解除/卸载任务、自动更新策略 | 系统软件管理与可信安装源；本轮未建设软件更新仓库 |
| 38 | 授权状态报告、受控激活任务、密钥加密和定时擦除 | Windows合法授权激活器；Linux可报告NOT_APPLICABLE |
| 39 | 分类/等级/阈值/作息避让/分级响应策略、风险上报、人工复核、定向收件箱 | 模型、课表消费、采样与干预由终端实现；无外部推送 |
| 40 | 护眼间隔、休息时间、允许暂停及暂停上限策略 | 护眼与倒计时执行器 |
| 41 | 受限探测目标、设备探测任务及报告、浏览器API检查 | 设备探测实现和对应TCP/UDP/TLS/RTSP测试服务 |
| 42 | 个人资料、通知偏好、有效授权、收件箱/已读、切换账号与窄屏样式 | 静默时段保存供未来主动提醒渠道使用；不是独立小程序 |
| 43 | 三种职务、教室范围、同步查看授权、手工分动作授权、停用清空同步、一键撤权 | 后续媒体/远控接口必须实际消费这些授权；本轮不声称媒体授权已联调 |
| 44 | 硬件型号限制、拔出提醒策略、USB状态报告 | 目标硬件传感器与提醒实现 |

## 认证、数据与幂等

管理前缀 `/api/v1/ops/extensions`，使用校内管理员JWT。ADMIN/OPERATOR可配置，AUDITOR只读但可维护自己的偏好/通知。教师与授权目录仅ADMIN；系统激活仅ADMIN。每次管理请求重查账号启用及实际角色。退出审批由ADMIN/OPERATOR或持有目标教室有效`release`授权的账号完成，核销时再次检查。所有读写固定本校。

设备前缀 `/api/v1/device-channel/{sn}/extensions`，必须使用对应SN的设备`mqttToken`作为Bearer；管理员JWT不能代替。所有设备入口都是POST，内部仍验证凭据；Spring白名单不表示匿名可用。

分页使用`offset=0&limit=20`，limit为1—100，返回`{items,total,offset,limit}`。数据库读取字段保留snake_case；控制台统一解码camelCase及JSON列。时间为Unix毫秒；统计区间`[from,to)`，最多366天。请求拒绝未声明字段和超范围值。

下发/动作/批量清权必须传规范UUID `requestId`，同一账号相同ID及内容返回首次结果；同ID内容变化409。保存策略、教师与授权更新使用`revision`乐观版本，不等于创建接口天然幂等；创建响应丢失应先查询，避免重复创建。报告/回执/素材分别使用稳定`reportId`/`reportId`/`requestId`重试，ID不能换设备或换内容。退出申请及核销各使用独立固定requestId。

指令复用CommandService事务、逐设备seq、签名、MQTT/HTTP补拉及回执状态机。已入队不代表执行成功；PUBACK不代表设备执行。新动作必须有设备心跳能力声明，否则整批409 `E_CAPABILITY_NOT_SUPPORTED`，不创建任务；旧通用指令API不能绕过。未实现扩展的Core不会被自动当成支持。

## 管理接口

下表路径均相对于管理前缀。完整参数校验以`FeatureSchema`为准。

| 方法 | 路径 | 参数/作用 |
| --- | --- | --- |
| GET | `/catalog` | 策略、动作与协议元信息 |
| GET | `/recipients` | 启用的校内通知接收账号摘要 |
| GET / POST | `/policies` | 查询可选feature；创建`{name,feature,enabled,deviceIds,config}` |
| PUT | `/policies/{id}` | 同创建，追加revision；类型不可变 |
| POST | `/policies/{id}/apply` | `{requestId,revision}`，创建签名任务返回taskId |
| POST | `/actions` | `{requestId,action,deviceIds,parameters}` |
| GET | `/jobs` | 逐设备任务及当前状态、结果、结构化错误 |
| GET | `/inventory` | 可选deviceId；每设备最新软件/系统清单 |
| GET | `/reports` | 必须kind，可选deviceId；USAGE/INVENTORY/RISK/NETWORK/WINDOW/USB |
| GET | `/analytics` | dimension=teacher/subject/device、from、to及分页 |
| POST | `/risks/{id}/review` | `{decision,note}`，CONFIRMED/FALSE_POSITIVE/IGNORED；最终复核不可覆盖 |
| GET / POST | `/teachers` | 目录或创建`{name,subject,userId,appointments,syncEnabled}` |
| PUT | `/teachers/{id}` | 同创建，追加revision |
| POST | `/teachers/sync` | 重建职务来源的查看授权 |
| POST | `/grants` | `{teacherId,roomIds,actions,expiresAt}`；手工授权 |
| PUT | `/grants/{id}` | 同创建，追加revision；同步来源不可手改 |
| DELETE | `/grants/{id}?revision=...` | 撤销非同步来源 |
| POST | `/grants/clear` | `{requestId,clearRevision,source}`；source=MANUAL/APPLICATION/ALL_MANUAL；目录hash从teachers响应取得 |
| GET / PUT | `/me` | 查询或保存`{revision,displayName,preferences}` |
| GET | `/me/alerts` | 仅当前账号的定向收件箱 |
| POST | `/me/alerts/{id}/read` | 标记已读，幂等 |
| GET | `/exit-requests` | 退出申请及过期/已核销状态 |
| POST | `/exit-requests/{id}/decision` | `{decision:"APPROVED"或"DENIED"}`；重复同审批返回原结果 |
| GET / POST | `/assets` | 查询kind；上传`{requestId,kind,name,mime,base64}` |
| DELETE | `/assets/{id}` | 删除未被策略、风险证据或有效指令引用的素材 |
| GET | `/assets/{id}/content` | 鉴权图片二进制，no-store/nosniff |
| GET | `/assets/{id}/preview` | 鉴权`{mime,base64}`，供控制台预览 |

策略feature与config：

| feature | config字段 |
| --- | --- |
| desktop | assistantVisible、breakLock、disablePasswordUnlock、lockWallpaperId（可空） |
| exit | requireIdentity、maxSessionMinutes（1—240） |
| popup | pickWindow、screenshotFilter、screenshotTemplateIds、superBlock、superBlockUntil、whiteWindows、aiRecognition、confidence（1—100） |
| software | autoUpdate、maintenanceStart/End（HH:mm）、allowUninstall、requireSigned、allowedAppIds |
| risk | avoidLessons、sampleSeconds（1—600）、verifySamples（1—10）、retentionDays（1—365）、categories、threshold、recipients、responses |
| eyecare | everyMinutes（1—180）、breakSeconds（10—600）、allowPause、pauseMaxMinutes（1—30） |
| usb | disconnectReminder、quietInLessons、hardwareModels（非空） |
| network | host（纯IP/主机名）、port、protocol（TCP/UDP/TLS/RTSP）、durationSeconds（1—30）、maxMbps（1—1000） |

风险recipients和responses分别为`{LOW:[],MEDIUM:[],HIGH:[]}`。前者为启用校内账号ID，后者每级至少一种NOTIFY/TTS/LOCK。categories支持sexual/violence/weapons/drugs/gambling/game/extremism/self-harm/fraud/other。通知按策略设备、类别、阈值、接收人及个人最低等级/开关过滤。收到风险只生成校内通知，不由服务端擅自追加锁屏任务。retentionDays是终端策略参数，不代表服务端已实现自动清理。

策略每次保存revision递增；queued_revision仅表示该版已创建指令，**不是全设备已生效**。首次下发后目标范围固定；更换范围需先停用并下发原策略，再新建。network是探测目标配置，从网络诊断发起任务，不下发常驻策略。

教师appointments格式`[{role:"HEAD_TEACHER|SUBJECT_TEACHER|DIRECTOR",roomIds:[...]}]`，职务不可重复；同步只授view。手工actions必须含view，可另外选listen/capture/evaluate/control/talk/release。停用同步仅删除SYNC来源。个人preferences为`{riskNotifications,minLevel,quietStart,quietEnd,timezone}`。

动作与设备能力：

| action | parameters | 所需能力 |
| --- | --- | --- |
| 策略下发（内部FEATURE_POLICY_APPLY） | 策略版本快照 | `extensions.policy.<feature>.v1` |
| SOFTWARE_INVENTORY | `{}` | `extensions.software.inventory.v1` |
| SOFTWARE_UNINSTALL | `{appId}`，必须在设备最新清单且有允许卸载策略 | `extensions.software.uninstall.v1` |
| SOFTWARE_DISABLE | `{appId,disabled}`，必须在最新清单 | `extensions.software.disable.v1` |
| OS_ACTIVATE | `{activationKey}`，五段产品密钥；仅ADMIN | `extensions.os.activate.v1` |
| NETWORK_PROBE | `{policyId}`，必须是启用network策略且设备在其范围内 | `extensions.network.probe.v1` |
| POPUP_PICK_WINDOW | `{}` | `extensions.popup.pick.v1` |

系统密钥只加密存于feature_request；签名载荷仅含activationRef，对应设备经POST activation/{ref}取回。管理列表、审计、云outbox不含密钥。10分钟取回窗口，到期或任务全部终结后每分钟清除密文。备份中可能含尚未擦除的密文，因此备份和主密钥需分开保管。设备取密钥及图片响应no-store。

## 设备接口

| POST路径（相对于设备前缀） | 请求/返回 |
| --- | --- |
| `/reports` | `{reportId,kind,occurredAt,data}`；返回`{reportId,accepted:true}` |
| `/command-receipts` | `{reportId,occurredAt,taskId,status,errorCode?}`；status=EXECUTING/PROGRESS/SUCCESS/FAILED，错误仅E_结构化码；同ID同内容不重复写回执 |
| `/activation/{ref}` | 返回`{activationKey}`，只能取自己的未终结且未过期任务 |
| `/exit-requests` | `{requestId,policyId,resourceId,reason}`，返回申请ID/状态/过期时间 |
| `/exit-requests/{id}/consume` | `{requestId}`；批准后五分钟窗口内一次核销，返回allowed/resourceId/releaseUntil；同核销ID恢复原临时退出截止时间 |
| `/assets` | `{requestId,kind,name,mime,base64}`，仅RISK_EVIDENCE/WINDOW_TEMPLATE |
| `/assets/{id}/download` | 返回id/mime/base64/sha256，仅自己的上传或有效签名策略已分配的图片 |

新报告及回执时间须在过去30天到未来5分钟；已持久化同一ID重试可恢复结果。NETWORK/WINDOW报告必须关联自己的对应任务，并同时写SUCCESS回执；不因乱序报告或迟到EXECUTING将终态回退。

| kind | data字段 |
| --- | --- |
| USAGE | teacherId?、subject、durationSeconds（0—86400）、useCount、blockedCount；每次为**增量** |
| INVENTORY | platform（Windows/Linux）、osVersion、licenseStatus（ACTIVATED/UNLICENSED/UNKNOWN/NOT_APPLICABLE）、apps（≤500） |
| INVENTORY.apps[] | appId、name、version?、publisher?、running、compliant；appId唯一 |
| RISK | category、level（LOW/MEDIUM/HIGH）、confidence（0—1）、summary（≤200）、appId?、domain?、evidenceRef?；只接域名摘要，不接完整URL |
| NETWORK | taskId、bandwidthMbps、jitterMs、lossPercent |
| WINDOW | taskId、process、title?、className?、windowId |
| USB | hardwareModel、connected、port |

素材限PNG/JPEG，实际解码检查，不接受SVG/外部URL；单张256KiB、最长边4096、最多800万像素；全校100项/20MiB。管理员上传LOCK_WALLPAPER/WINDOW_TEMPLATE。风险evidenceRef必须引用对应设备上传的RISK_EVIDENCE；校内留存，不上传云端。删除、策略引用与风险证据写入有事务互斥，防止删后悬空。

示例（用真实设备UUID替换，不宣称现有Core支持）：

```json
{"requestId":"a6b9ef5b-dfbc-4e50-875c-7d619a01edb5","action":"SOFTWARE_INVENTORY","deviceIds":["ca79bccd-ab40-4f58-9c4a-2842741d5807"],"parameters":{}}
```

```json
{"reportId":"3282cb05-7f34-44c4-90ed-34476447d632","kind":"INVENTORY","occurredAt":1794690000000,"data":{"platform":"Linux","osVersion":"Ubuntu 24.04","licenseStatus":"NOT_APPLICABLE","apps":[{"appId":"org.example.teaching","name":"教学软件","version":"1.0","publisher":"学校","running":true,"compliant":true}]}}
```

## 验证与边界

实际命令、真实MySQL、HTTP角色/设备隔离、并发幂等、素材/密钥、前端与浏览器结果见 [验收记录](../../web/docs/feature-extensions-verification-2026-11-15.md)。本轮未运行真实EMQX、真实Core扩展执行、AI模型、媒体探测或Linux资源压测；这些不得标记通过。Windows/Linux服务端共用JAR，终端平台和硬件能力按实际实现分别声明。
