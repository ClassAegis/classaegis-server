// 只用于 ?demo=1 的只读示例。不会提交 API，也不会伪造操作成功。
const now = Date.now()
export const sampleDevices = [
  { id: 'demo-d1', sn: 'CLASS-701', name: '七年级 · 1 班', online: true, capabilities: ['SEND_MESSAGE', 'DIAGNOSTICS_COLLECT'] },
  { id: 'demo-d2', sn: 'CLASS-702', name: '七年级 · 2 班', online: true, capabilities: ['SEND_MESSAGE', 'DIAGNOSTICS_COLLECT'] },
  { id: 'demo-d3', sn: 'CLASS-801', name: '八年级 · 1 班', online: false, capabilities: ['SEND_MESSAGE', 'DIAGNOSTICS_COLLECT'] },
  { id: 'demo-d4', sn: 'LAB-001', name: '信息技术教室', online: true, capabilities: ['DEVICE_INFO'] },
]
const content = { title: '离校前请检查教室设备', body: '请关闭投影与照明，确认教室设备已妥善保管。谢谢配合。', priority: 'NORMAL', mode: 'normal', ttlSeconds: 30 }
const notifications = [
  { id: 'demo-n1', ...content, createdAt: now - 1800000, expiresAt: now + 3600000, targetCount: 3, acknowledgedCount: 1, createdBy: '校园管理员', taskId: 'demo-task1' },
  { id: 'demo-n2', title: '网络维护提醒', body: '今天 18:00 至 18:30 将进行校内网络维护。', priority: 'IMPORTANT', mode: 'marquee', ttlSeconds: 60, createdAt: now - 7200000, expiresAt: now + 7200000, targetCount: 2, acknowledgedCount: 0, createdBy: '值班运维' },
]
const configurations = sampleDevices.map((device, index) => ({ deviceId: device.id, revision: index === 3 ? 0 : 3, appliedRevision: index === 2 ? 2 : index === 3 ? 0 : 3, desired: index === 3 ? {} : { audio: { volume: 65, muted: false }, notifications: { defaultMode: 'normal', ttlSeconds: 30, timeZone: 'Asia/Shanghai', quietHours: [{ start: '08:00', end: '08:45' }] } }, observed: index === 3 ? {} : { audio: { volume: index === 1 ? 32 : 65, muted: false } }, state: ['APPLIED', 'DRIFTED', 'PENDING', 'APPLIED'][index], lastSyncAt: index === 3 ? 0 : now - (index === 2 ? 7200000 : 15000) }))
const reports = [{ id: 'demo-r1', deviceId: 'demo-d1', requestId: 'demo-request1', summary: 'Core 与 Ability 连接正常，配置版本已对齐', sizeBytes: 832, createdAt: now - 900000, report: 'ClassAegis 设备诊断 · 示例\n\n设备：CLASS-701\nCore：0.1.0\nAbility：已连接\nMQTT：已连接\n期望配置版本：3\n已应用配置版本：3\n待传回执：0\n\n日志节选（已脱敏）\n[INFO] configuration sync complete\n[INFO] Authorization: [REDACTED]\n\n此报告为界面示例，未读取真实设备。' }]
export function demoGet(path) {
  const url = new URL(path, 'http://demo.local'), parts = url.pathname.split('/').filter(Boolean)
  const offset = Number(url.searchParams.get('offset') || 0), limit = Number(url.searchParams.get('limit') || 50)
  const page = rows => structuredClone(rows.slice(offset, offset + limit))
  if (parts[0] === 'devices') {
    if (parts[1]) return structuredClone(sampleDevices.find(d => d.id === parts[1]))
    const q = (url.searchParams.get('q') || '').toLowerCase()
    return page(sampleDevices.filter(d => `${d.name} ${d.sn}`.toLowerCase().includes(q)))
  }
  if (parts[0] === 'device-groups') return []
  if (parts[0] === 'notifications') {
    if (!parts[1]) return page(notifications)
    const notification = notifications.find(n => n.id === parts[1]) || notifications[0]
    const deliveries = sampleDevices.slice(0, notification.targetCount).map((d, i) => ({ targetId: `demo-target${i}`, deviceId: d.id, name: d.name, sn: d.sn, state: ['ACKNOWLEDGED', 'DISPLAYED', 'PENDING'][i], commandStatus: ['SUCCESS', 'SUCCESS', 'PENDING'][i], stateTs: now - 1600000, msgId: `demo-msg${i}` }))
    return structuredClone({ notification, deliveries, events: [{ eventId: 'demo-event1', targetId: 'demo-target0', state: 'RECEIVED', businessTs: now - 1750000, receivedAt: now - 1749000 }, { eventId: 'demo-event2', targetId: 'demo-target0', state: 'ACKNOWLEDGED', businessTs: now - 1600000, receivedAt: now - 1599000 }] })
  }
  if (parts[0] === 'notification-templates') return [{ id: 'demo-t1', name: '离校检查', revision: 2, content: structuredClone(content), updatedAt: now - 86400000 }]
  if (parts[0] === 'device-configurations') return parts[1] ? structuredClone(configurations.find(c => c.deviceId === parts[1])) : page(configurations.map(c => ({ ...sampleDevices.find(d => d.id === c.deviceId), ...c })))
  if (parts[0] === 'diagnostics') {
    if (parts[1] === 'requests') return page([{ id: 'demo-request1', deviceId: 'demo-d1', taskId: 'demo-task3', name: sampleDevices[0].name, sn: sampleDevices[0].sn, createdAt: now - 1000000, expiresAt: now - 400000, commandStatus: 'SUCCESS', reportId: 'demo-r1' }, { id: 'demo-request2', deviceId: 'demo-d3', taskId: 'demo-task4', name: sampleDevices[2].name, sn: sampleDevices[2].sn, createdAt: now - 120000, expiresAt: now + 480000, commandStatus: 'PENDING' }].filter(r => !url.searchParams.get('deviceId') || r.deviceId === url.searchParams.get('deviceId')))
    if (parts[2]) return structuredClone(reports.find(r => r.id === parts[2]))
    return page(reports.filter(r => !url.searchParams.get('deviceId') || r.deviceId === url.searchParams.get('deviceId')).map(r => ({ ...sampleDevices.find(d => d.id === r.deviceId), ...r })))
  }
  return []
}
