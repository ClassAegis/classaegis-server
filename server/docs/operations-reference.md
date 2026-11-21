# 场地、周期计划、课表、异常与备份

对应用户选择的 01、02、15、23、32。Java 25 / Spring Boot 4.1.2；新增 Flyway V4，Windows/Linux 使用同一套业务代码。本批没有修改终端客户端或接入巡视媒体。

## 权限及通用约定

以下路径统一以 `/api/v1/ops` 为前缀，使用现有管理员 Bearer JWT；学校取部署身份，不接受请求切换学校。ADMIN/OPERATOR 可写，AUDITOR 可读；`/storage` 及其子路径全部仅 ADMIN。JSON 请求上限 1MiB。更新携带当前 `revision`，冲突返回 409 `E_REVISION_CONFLICT`，刷新后重新编辑，不能强行覆盖。

列表字段沿用数据库 snake_case；前端统一转换为 camelCase。日期使用 `YYYY-MM-DD`，时刻使用 `HH:mm`，时间戳为 epoch 毫秒。分页 offset≥0、limit 为1–100。

## 场地与资产

| 方法/路径 | 输入或行为 |
| --- | --- |
| GET `/places` | 场地、年级班级、设备数，上限2000场地 |
| POST `/places` | `{name,kind,parentId,gradeName?,className?}` |
| PUT `/places/{id}` | 同上及revision；kind创建后不变 |
| DELETE `/places/{id}?revision=…` | 存在下级、设备或课表引用时拒绝 |
| GET `/assets?q=&placeId=&online=&offset=0&limit=20` | `{items,total,offset,limit}`；online可省略或true/false，楼栋楼层筛选包含后代 |
| GET `/assets/locations?deviceIds=…` | 最多100个逗号分隔UUID，仅返回本校设备资产的device_id/place_id；用于真实课表与设备关联 |
| PUT `/assets/{deviceId}` | `{revision,placeId,assetCode,notes}`；资产编号校内唯一 |
| POST `/assets/import` | `{rows:[{sn,revision,placeId,assetCode,notes}]}`，1–100行整批事务；仅维护已激活设备 |

层级固定 BUILDING→FLOOR→ROOM，同级同名禁止；年级和班级仅挂教室。控制台提供本页 CSV 导出与导入预览，五列为 SN/资产编号/教室ID/备注/版本。导出仅当前页，不声称全量导出；导入失败不部分写入。

## 周期控制计划

| 方法/路径 | 行为 |
| --- | --- |
| GET/POST `/schedules` | 查询/创建计划 |
| PUT `/schedules/{id}` | 编辑、启停；保留历史，首版不删除计划 |
| POST `/schedules/preview` | `{definition}`，返回严格晚于当前时刻的后5次执行时间 |
| POST `/schedules/{id}/run` | `{requestId:UUID}`；同计划相同requestId返回同次执行，新requestId创建新任务 |
| GET `/schedules/{id}/runs?offset=0&limit=20` | 运行状态、逐设备成功/失败/总数、taskId |

```json
{
  "name": "课后设备状态检查", "revision": 1, "enabled": false,
  "definition": {
    "type": "DEVICE_INFO", "payload": {}, "deviceIds": ["设备UUID"],
    "days": [1,2,3,4,5], "time": "18:00", "zone": "Asia/Shanghai",
    "startDate": "2026-11-14", "endDate": "2027-07-01", "validSeconds": 600
  }
}
```

动作仅 DEVICE_INFO、LOCK_SCREEN、UNLOCK_SCREEN、SET_VOLUME（payload.volume=0–100）、REBOOT。目标1–100台，指令有效期30–86400秒，日期跨度最多5年。每日选择周一至周日即可。仍由统一 CommandService 校验和创建指令；不新增绕过签名或回执的投递通道。

每10秒扫描；计划锁、运行记录唯一键、指令落库同一事务，重启不重复创建同一执行时段。漏过5分钟记录SKIPPED并推进，不集中补跑；参数失效记录FAILED；数据库故障不推进。DST不存在时段跳过，重复时段仅取较早一次。CREATED仅表示指令已落库，结果由逐设备回执决定；离线设备仍受指令有效期限制。不承诺终端动作任意崩溃下恰好执行一次。

## 完整课表与多作息

| 方法/路径 | 行为 |
| --- | --- |
| GET `/timetables` | 最多50份摘要，不在轮询中返回整份课程 |
| POST `/timetables` | 新建默认未启用 |
| GET/PUT `/timetables/{id}` | 读取完整文档/全量校验保存 |
| POST `/timetables/{id}/enable` | `{revision,enabled}`，校级事务锁及唯一索引保证全校仅一份启用 |
| DELETE `/timetables/{id}?revision=…` | 只允许删除未启用计划 |
| GET `/timetables/resolve?mode=current` | 可选date/time；默认使用课表时区当前时间，mode为current/next |
| GET `/timetables/{id}/workbook?template=true` | `{filename,base64}`，模板/导出xlsx |
| POST `/timetables/{id}/import-preview` | `{revision,base64}`，不写库；返回rows/mergedLessons/errors/revision |

```json
{
  "name":"秋季学期","startDate":"2026-09-01","endDate":"2027-01-31",
  "zone":"Asia/Shanghai","revision":1,
  "profiles":[{"id":"normal","name":"常规作息","periods":[
    {"id":"p1","name":"第一节","start":"08:00","end":"08:40"}
  ]}],
  "roomProfiles":{"教室UUID":"normal"},
  "lessons":[{"roomId":"教室UUID","day":1,"periodId":"p1","subject":"语文","teacher":"林老师"}]
}
```

最多20套作息，每套1–16节；最多5000课程。开始日期创建后不可改。作息课节不得重叠；同一教室/星期/课节唯一；教师按真实时间检查撞课，包含跨作息类型。空教师不冒用管理员身份。控制台保存和启用分开，编辑未保存时禁止Excel导入导出。

xlsx首个工作表五列：教室/星期/课节/科目/授课人。教室名称必须唯一可匹配；重名教室请用页面录入。最多768KiB、2000条导入课程、100个zip项/10MiB解压；拒绝公式、DTD和外部实体。预览通过后用PUT提交mergedLessons及原revision，同格覆盖、其他课程保留。不是CSV改扩展名。

真实点播列表通过资产教室归属关联已启用课表，30秒刷新，当前仍仅覆盖巡视页已加载的前100台设备。每个教室按自身作息计算，课间取下课节、放学后/学期外为空。点播元数据已接入，实时画面、录制和远控另属媒体模块。

## 健康与异常

GET `/health/issues?state=OPEN&offset=0&limit=20`（ALL/OPEN/ACKNOWLEDGED/RESOLVED）；GET `/health/issues/{id}`查看事件；POST `/health/issues/{id}/acknowledge`确认；POST `/health/scan`立即评估；GET `/health/scores`分页评分。

每分钟按200设备分批扫描。100分起：离线/心跳超过3分钟扣30，storageFreeMB<2048扣25，memoryFreeMB<512扣15，近24小时失败/过期指令≥3扣20。这是可解释的规则分，不是硬件检测结论。无资源指标如实提示；离线或未知指标不能作为旧资源异常恢复证据。确认不等于恢复；真实恢复后生成RESOLVED事件，复发重新打开同一设备规则异常并追加OPEN事件。首版异常事件详情未分页。

## 校内存储与备份

GET `/storage` 返回磁盘空间、密钥可用状态、策略、备份汇总和云积压。PUT `/storage/policy` 输入 `{revision,enabled,retentionDays,intervalHours}`；GET `/storage/backups`分页；POST同路径输入`{requestId:UUID}`排队；POST `/storage/backups/{id}/verify`做恢复前完整性检查。

MySQL一致性只读快照，覆盖33张业务表及迁移版本/checksum，GZIP后64KiB分块AES-256-GCM认证，另存SHA256。备份密钥独立于master.key，不放归档中；媒体、安装包和外部密钥不在快照内。备份排队与业务事务分开，独立单线程工作器；同一时间最多一份排队/执行。中断RUNNING变FAILED并清理残件，QUEUED继续。完成原子重命名后自动全量校验。

| 配置 | 默认/用途 |
| --- | --- |
| SP_OPERATIONS_JOBS_ENABLED | true；定时计划、健康和备份工作器总开关 |
| SP_BACKUP_DIRECTORY | ./data/backups，必须是本地可信可写目录 |
| SP_BACKUP_KEY_FILE | 空；32字节Base64文件，缺失仅禁用备份，不阻塞校内启动 |
| SP_BACKUP_MAX_BYTES | 1073741824，单份归档输出上限；还保留128MiB磁盘余量，空闲不足256MiB拒绝执行 |

策略默认关闭自动备份、每24小时、保留30天；可设1–168小时/1–3650天。只清本模块过期归档，至少保留一份已校验的新备份，不删除业务表或审计。Linux目录700；Windows原生初始化限制到部署账号/SYSTEM，变更运行身份时另行赋权。

### 已部署实例新增备份密钥

新部署的原生/Compose初始化已包含backup.key。已有实例不要重跑初始化，不要覆盖旧密钥；任选对应方式生成一个此前不存在的文件，配置绝对路径后重启。生成后将密钥单独离线备份；原始主密钥/JWT/Broker密钥也须分别保管。

PowerShell（原生；Compose将路径改成deploy/backup-secrets/backup.key）：

```powershell
$backupKeyPath = 'E:\ClassAegis\runtime\secrets\backup.key'
if (Test-Path -LiteralPath $backupKeyPath) { throw '文件已存在，停止，禁止覆盖' }
$backupKeyParent = Split-Path -Parent $backupKeyPath
New-Item -ItemType Directory -Force -Path $backupKeyParent | Out-Null
$backupKeyBytes = [byte[]]::new(32)
[Security.Cryptography.RandomNumberGenerator]::Fill($backupKeyBytes)
[IO.File]::WriteAllText($backupKeyPath, [Convert]::ToBase64String($backupKeyBytes))
$backupIdentity = [Security.Principal.WindowsIdentity]::GetCurrent().Name
icacls $backupKeyPath /inheritance:r /grant:r "${backupIdentity}:F" 'SYSTEM:F'
```

Linux（原生路径示例；Compose目录使用backup-secrets，父目录700、文件444，单文件只读挂载供容器UID10001读取）：

```bash
umask 077
backup_key_path=/opt/classaegis/secrets/backup.key
test ! -e "$backup_key_path" || exit 1
(set -o noclobber; openssl rand -base64 32 > "$backup_key_path")
chmod 600 "$backup_key_path"
```

Compose升级前必须先创建`deploy/backup-secrets/backup.key`再启动，防止Docker将缺失的文件路径当目录创建。不要将整个宿主700密钥目录挂载成容器密钥目录；当前配置使用单文件bind。Docker/Linux部署未在本轮实机验收。

### 离线恢复

先停止原SP并保存当前数据库，使用**独立空MySQL数据库**及同一版本JAR。恢复工具不启动Spring、不关闭外键、不覆盖非空业务表；目标迁移checksum必须与归档一致。

```powershell
$env:SP_RESTORE_DB_URL='jdbc:mysql://127.0.0.1:3306/sp_restore?serverTimezone=UTC'
$env:SP_RESTORE_DB_USER='restore_operator'
$env:SP_RESTORE_DB_PASSWORD='<目标库密码>'
$env:SP_RESTORE_FILE='E:\Backups\<备份UUID>.caeb'
$env:SP_BACKUP_KEY_FILE='E:\OfflineKeys\backup.key'
java -jar classaegis-server-0.1.0-SNAPSHOT.jar --prepare-restore-db
java -jar classaegis-server-0.1.0-SNAPSHOT.jar --restore-backup
```

Linux使用相同环境变量与Java参数。prepare只向目标库应用迁移；先完整认证归档再事务插入，失败回滚。恢复后自动备份关闭、历史备份标记不可用（不假设归档文件也恢复了）。分别恢复原master.key/JWT/Broker密钥，确认学校代码一致，再将SP连接到恢复库启动；旧实例保持离线，避免两个相同云安装身份同时运行。归档兼容当前格式及精确迁移版本，不声称跨版本自动恢复。

实际命令、测试结果及未测边界见 [本批验收记录](../../web/docs/operations-verification-2026-11-14.md)。
