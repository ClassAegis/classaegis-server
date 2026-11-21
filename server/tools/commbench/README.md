# 通信压测工具

通过真实 SP 管理 API 激活专用测试设备，每台设备建立独立 MQTT 连接；收到 DEVICE_INFO 后模拟 EXECUTING、SUCCESS。不会执行终端业务动作。只能用于专用测试实例、测试数据库与测试 Broker；设备凭据 fixture 必须放在忽略目录，结果 JSON 不含凭据。

```powershell
go mod tidy
go build -o E:/ClassAegis/.tools/commbench.exe .
go vet ./...
E:/ClassAegis/.tools/commbench.exe -mode prepare -base http://127.0.0.1:18091 -user benchadmin -password-file <密码文件> -fixture <私密fixture路径> -devices 1000
E:/ClassAegis/.tools/commbench.exe -base http://127.0.0.1:18091 -user benchadmin -password-file <密码文件> -fixture <私密fixture路径> -devices 1000 -rounds 3 -output <无凭据结果路径>
```

默认串行建立连接。`-connect-concurrency 100 -reconnect-burst` 会并行建连，断开全部连接后按相同并发重新连接和订阅，再开始发指令；connectSetupMs 包括首次建连、断开和重连，不是单次 TLS 重连耗时。

每轮每个 HTTP 批次最多 100 台，先执行一轮预热，再执行默认三轮测量。时间从该批 HTTP 请求开始计到 MQTT 收到，以及目标 executing_at 写入；不代表纯网络 RTT。executing_at 在服务端处理 EXECUTING／SUCCESS 事务中生成，指标名称 claimPersisted 不包含 COMMIT 返回前的额外 fsync 时间。客户端随后查询到最终 SUCCESS，因此成功数表示终态已可读。duplicates 包含预热及测量期间所有重复收到的消息。

本轮 fixture 的在线状态通过专用库预置；模拟客户端不会发送周期心跳，较长测试应独立补充心跳或在每个场景前刷新在线状态。比较新旧实现时使用同一 fixture、相同 MySQL 持久化配置，每场景清理专用库任务历史，避免历史量差异。结果必须标注 Broker、数据库、并发和环境限制；NanoMQ 结果不替代 EMQX 认证、ACL 或持久会话验收。
