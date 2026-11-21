import { sampleDevices } from '../components/campus/fixtures.js'

export const copy = value => JSON.parse(JSON.stringify(value))
const id = () => crypto.randomUUID()
const requireValue = (value, message) => { if (!value) throw new Error(message) }
const validDate = value => /^\d{4}-\d{2}-\d{2}$/.test(value || '') && Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value
const validTime = value => /^([01]\d|2[0-3]):[0-5]\d$/.test(value || '')
const inRange = (value, min, max) => Number.isInteger(value) && value >= min && value <= max
export const weekdays = ['一', '二', '三', '四', '五', '六', '日']
export function createOperationsWorkspace(demo) {
  const places = [
    { id: 'b1', name: '教学楼 A', kind: 'BUILDING', parentId: '', revision: 0 },
    { id: 'f1', name: '二楼', kind: 'FLOOR', parentId: 'b1', revision: 0 },
    ...sampleDevices.map((d, i) => ({ id: `r${i}`, name: d.name, kind: 'ROOM', parentId: 'f1', gradeName: i < 2 ? '七年级' : '', className: i < 2 ? `${i + 1}班` : '', revision: 0 })),
  ]
  return {
    places: demo ? places : [], assets: demo ? sampleDevices.map((d, i) => ({ ...copy(d), placeId: `r${i}`, assetCode: `ZC-2026-${String(i + 1).padStart(3, '0')}`, notes: '', revision: 0 })) : [],
    schedules: demo ? [{ id: 's1', name: '每日设备巡检', enabled: false, revision: 0, definition: { type: 'DEVICE_INFO', payload: {}, deviceIds: ['demo-d1', 'demo-d3'], days: [1,2,3,4,5], time: '07:30', zone: 'Asia/Shanghai', startDate: '2026-01-01', endDate: '2027-12-31', validSeconds: 600 } }] : [],
    runs: [],
    files: demo ? [{ id: 'file1', name: '教室设备使用指南', fileName: '设备使用指南.pdf', size: 1468006, sha256: 'a'.repeat(64), notes: '示例元数据，无实际文件内容', example: true }] : [],
    software: demo ? [{ id: 'soft1', name: '教学工具（示例）', fileName: 'classroom-tool.msi', size: 29360128, sha256: 'b'.repeat(64), version: '1.0.0', platform: 'Windows', architecture: 'x64', silent: false, args: '', successCodes: '0,3010', timeout: 30, restart: 'never', notes: '示例元数据，无实际安装包', example: true }] : [],
    upgrades: demo ? [{ id: 'upgrade1', name: 'Core 升级设置（示例）', fileName: 'core-demo.zip', size: 12582912, sha256: 'c'.repeat(64), version: '0.2.0-demo', platform: 'Windows', architecture: 'x64', component: 'Core', minVersion: '0.1.0', signature: 'demo-release-key', notes: '示例元数据，并非可用升级包', example: true }] : [], tasks: [],
    policies: demo ? [{ id: 'p1', name: '教室课后节能', enabled: false, days: [1,2,3,4,5], start: '18:00', end: '23:00', idle: 15, action: 'lock', bootLock: false, wakeLock: true, reminder: 60, allowCancel: true, deviceIds: ['demo-d1', 'demo-d2'] }] : [],
    audio: [], bells: demo ? [{ id: 'bell1', name: '工作日上课铃', enabled: false, audioId: '', days: [1,2,3,4,5], time: '08:00', volume: 60, loops: 1, deviceIds: ['demo-d1', 'demo-d2'] }] : [],
    countdowns: demo ? [{ id: 'count1', name: '期末复习', date: '2027-01-15', text: '每天进步一点点', color: '#3478ed', enabled: false, deviceIds: ['demo-d1'] }] : [],
  }
}
export function nextScheduleRuns(d, now = Date.now()) {
  requireValue(['DEVICE_INFO','LOCK_SCREEN','UNLOCK_SCREEN','SET_VOLUME','REBOOT'].includes(d.type), '请选择支持的控制动作')
  requireValue(d.deviceIds?.length && new Set(d.deviceIds).size === d.deviceIds.length, '请选择目标设备，且不能重复')
  requireValue(d.days?.length && d.days.every(v => Number.isInteger(v) && v >= 1 && v <= 7), '请选择执行星期')
  requireValue(/^([01]\d|2[0-3]):[0-5]\d$/.test(d.time), '执行时间无效')
  requireValue(validDate(d.startDate) && validDate(d.endDate) && d.startDate <= d.endDate, '开始和结束日期无效')
  requireValue(d.validSeconds >= 30 && d.validSeconds <= 86400, '指令有效期须为30—86400秒')
  if (d.type === 'SET_VOLUME') requireValue(Number.isInteger(d.payload?.volume) && d.payload.volume >= 0 && d.payload.volume <= 100, '音量须为0—100')
  let formatter
  try { formatter = new Intl.DateTimeFormat('sv-SE', { timeZone: d.zone, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }) } catch { throw new Error('计划时区无效') }
  // 按时区换算候选日期，避免把浏览器本地时区当作计划时区。
  const local = t => Object.fromEntries(formatter.formatToParts(t).map(p => [p.type, p.value]))
  const start = local(now), base = Math.max(Date.parse(`${start.year}-${start.month}-${start.day}T00:00:00Z`), Date.parse(`${d.startDate}T00:00:00Z`)), result = []
  for (let i = 0; i < 370 && result.length < 5; i++) {
    const date = new Date(base + i * 86400000), day = date.toISOString().slice(0, 10)
    if (day < d.startDate || day > d.endDate || !d.days.includes(date.getUTCDay() || 7)) continue
    const wall = Date.parse(`${day}T${d.time}:00Z`)
    let timestamp = wall
    for (let attempt = 0; attempt < 3; attempt++) { const p = local(timestamp); timestamp += wall - Date.parse(`${p.year}-${p.month}-${p.day}T${p.hour}:${p.minute}:00Z`) }
    const p = local(timestamp)
    if (`${p.year}-${p.month}-${p.day}` === day && `${p.hour}:${p.minute}` === d.time && timestamp > now) result.push(timestamp)
  }
  return result
}
export function createOperationsDemoRequest(state) {
  return async (path, method = 'GET', body) => {
    const url = new URL(path, 'http://demo.local'), parts = url.pathname.split('/').filter(Boolean), [resource, key, action] = parts
    const page = rows => rows.slice(Number(url.searchParams.get('offset') || 0), Number(url.searchParams.get('offset') || 0) + Number(url.searchParams.get('limit') || 20))
    const revision = row => requireValue(row && Number(body?.revision ?? url.searchParams.get('revision')) === row.revision, '数据版本已变更，请刷新后重试')
    if (resource === 'places') {
      if (method === 'GET') return copy(state.places.map(p => ({ ...p, deviceCount: state.assets.filter(a => a.placeId === p.id).length })))
      const row = state.places.find(p => p.id === key)
      if (method === 'DELETE') { revision(row); requireValue(!state.places.some(p => p.parentId === key) && !state.assets.some(a => a.placeId === key), '场地仍有下级或关联设备'); state.places.splice(state.places.indexOf(row), 1); return }
      requireValue(body.name?.trim(), '请输入场地名称')
      const parentKind = { FLOOR: 'BUILDING', ROOM: 'FLOOR' }[body.kind]
      requireValue(['BUILDING','FLOOR','ROOM'].includes(body.kind), '场地类型无效')
      if (parentKind) requireValue(state.places.some(p => p.id === body.parentId && p.kind === parentKind), '请选择正确的上级场地')
      if (row) { revision(row); requireValue(body.kind === row.kind, '不能修改已有场地类型') }
      const value = { ...copy(body), name: body.name.trim(), id: key || id(), revision: row ? row.revision + 1 : 0 }
      if (row) Object.assign(row, value); else state.places.push(value)
      return
    }
    if (resource === 'assets') {
      if (method === 'GET') { const q = (url.searchParams.get('q') || '').toLowerCase(), room = url.searchParams.get('placeId'), online = url.searchParams.get('online')
        const under = placeId => placeId === room || Boolean(state.places.find(p => p.id === placeId)?.parentId && under(state.places.find(p => p.id === placeId).parentId))
        const rows = state.assets.filter(a => `${a.name} ${a.sn} ${a.assetCode}`.toLowerCase().includes(q) && (!room || under(a.placeId)) && (online === null || String(a.online) === online)).map(a => ({ ...a, ...Object.fromEntries(['gradeName','className'].map(k => [k, state.places.find(p => p.id === a.placeId)?.[k]])) }))
        return copy({ items: page(rows), total: rows.length })
      }
      const updates = key === 'import' ? body.rows : [{ ...body, sn: state.assets.find(a => a.id === key)?.sn }]
      const seen = new Set()
      const changes = updates.map(b => { const row = state.assets.find(a => a.sn === b.sn); requireValue(!seen.has(b.sn), '导入包含重复SN'); seen.add(b.sn); revisionForAsset(row, b); requireValue(!b.placeId || state.places.some(p => p.id === b.placeId && p.kind === 'ROOM'), '所属教室不存在'); return [row, b] })
      changes.forEach(([row, b]) => Object.assign(row, { assetCode: b.assetCode || '', placeId: b.placeId || '', notes: b.notes || '', revision: row.revision + 1 }))
      return
    }
    if (resource === 'schedules') {
      if (key === 'preview') return { nextRuns: nextScheduleRuns(body.definition) }
      const row = state.schedules.find(s => s.id === key)
      if (action === 'runs') return copy(page(state.runs.filter(r => r.scheduleId === key)))
      if (action === 'run') { requireValue(row, '计划不存在'); const existing = state.runs.find(r => r.requestId === body.requestId); if (existing) return copy(existing)
        const targets = row.definition.deviceIds.map(deviceId => state.assets.find(a => a.id === deviceId))
        const failed = targets.filter(d => !d?.online).length
        const run = { id: id(), scheduleId: key, requestId: body.requestId, scheduledAt: Date.now(), source: 'MANUAL', state: failed ? 'FAILED' : 'COMPLETED', targetCount: targets.length, failedCount: failed, successCount: targets.length - failed, taskId: `demo-${id()}`, errorCode: failed ? '模拟：设备离线' : '' }; state.runs.unshift(run); return copy(run)
      }
      if (method === 'GET') return copy(state.schedules.map(s => ({ ...s, nextRunAt: s.enabled ? nextScheduleRuns(s.definition)[0] : null })))
      requireValue(body.name?.trim(), '请输入计划名称'); const times = nextScheduleRuns(body.definition)
      requireValue(!body.enabled || times.length, '有效期内没有未来执行时间')
      requireValue(body.definition.deviceIds.every(deviceId => state.assets.some(a => a.id === deviceId)), '目标设备不存在')
      if (key) revision(row)
      const value = { ...copy(body), id: key || id(), revision: row ? row.revision + 1 : 0 }
      if (row) Object.assign(row, value); else state.schedules.unshift(value)
      return
    }
    throw new Error('此演示入口暂不支持该操作')
  }
}
function revisionForAsset(row, body) { requireValue(row, 'SN对应设备不存在，导入不能激活设备'); requireValue(row.revision === body.revision, '设备资产版本冲突') }

export function validateDraft(kind, form) {
  if (!form.name?.trim()) return '请输入名称'
  if (kind === 'files' || kind === 'software' || kind === 'upgrades') {
    if (!form.fileName || !Number.isFinite(form.size) || form.size <= 0 || form.size > 256 * 1048576) return '请选择非空文件（最大256MiB）'
    if (!/^[a-f\d]{64}$/i.test(form.sha256 || '')) return '请等待本地SHA-256摘要计算完成'
    if (kind !== 'files' && !form.version?.trim()) return '请输入版本号'
    if (kind === 'software' && form.silent && !form.args?.trim()) return '启用静默安装时需明确填写参数'
    if (kind === 'software' && !inRange(form.timeout, 1, 180)) return '安装超时须为1—180分钟'
    if (kind === 'upgrades' && !form.signature?.trim()) return '请填写签名校验公钥标识'
    return ''
  }
  if (!form.deviceIds?.length || form.deviceIds.length > 100 || new Set(form.deviceIds).size !== form.deviceIds.length) return '请选择1—100台不重复的目标设备'
  if (kind !== 'countdowns') {
    if (!form.days?.length || !form.days.every(d => inRange(d, 1, 7))) return '请选择执行星期'
    if (kind === 'policies') {
      if (!validTime(form.start) || !validTime(form.end) || form.start === form.end) return '请设置不同的开始、结束时间；支持跨午夜'
      if (!inRange(form.idle, 1, 240) || !inRange(form.reminder, 30, 600) || !['lock','sleep','shutdown'].includes(form.action)) return '空闲阈值、提醒时间或动作无效'
    }
    if (kind === 'bells' && (!validTime(form.time) || !form.audioId || !inRange(form.volume, 0, 100) || !inRange(form.loops, 1, 10))) return '请选择有效的响铃时间、素材、音量和播放遍数'
  } else if (!validDate(form.date)) return '请选择目标日期'
  return ''
}
export function validateDelivery(kind, form) {
  if (!form.deviceIds?.length || form.deviceIds.length > 100 || new Set(form.deviceIds).size !== form.deviceIds.length) return '请选择1—100台不重复的目标设备'
  if (kind === 'files' && !form.destination?.trim()) return '请输入终端保存目录'
  if (form.timing === 'window' && (!validTime(form.start) || !validTime(form.end) || form.start === form.end)) return '请设置有效的维护窗口'
  if (!inRange(form.bandwidth, 1, 100) || !inRange(form.validHours, 1, 168)) return '限速须为1—100MB/s，有效期须为1—168小时'
  if (kind !== 'upgrades' && !inRange(form.concurrency, 1, 50)) return '并行数量须为1—50台'
  if (kind === 'upgrades' && (!Number.isInteger(form.batchSize) || form.batchSize < 1 || form.batchSize > 100)) return '分批数量须为1—100台'
  return ''
}
export function createDemoTask(kind, item, settings, devices) {
  const error = validateDelivery(kind, settings); if (error) throw new Error(error)
  requireValue(settings.deviceIds.every(key => devices.some(d => d.id === key)), '目标设备不存在')
  return { id: id(), kind, name: item.name, version: item.version, itemId: item.id, snapshot: copy(item), settings: copy(settings), createdAt: Date.now(), status: '待模拟', targets: settings.deviceIds.map(key => ({ deviceId: key, name: devices.find(d => d.id === key).name, state: '待模拟', progress: 0, reason: '', attempts: 0 })) }
}
export function simulateTask(task, devices) {
  if (task.status === '已取消' || task.status === '演示完成') return
  if (task.settings.pauseOnFailure && task.targets.some(t => t.state === '演示失败')) return
  const pending = task.targets.filter(t => t.state === '待模拟')
  const limit = task.kind === 'upgrades' ? task.settings.batchSize : pending.length
  for (const target of pending.slice(0, limit)) {
    target.attempts++
    if (!devices.find(d => d.id === target.deviceId)?.online) { target.state = '演示失败'; target.reason = '示例设备离线；可重试或取消'; target.progress = 0; if (task.settings.pauseOnFailure) break }
    else { target.state = '演示完成'; target.reason = ''; target.progress = 100 }
  }
  task.status = task.targets.some(t => t.state === '演示失败') ? '有失败' : task.targets.some(t => t.state === '待模拟') ? '待模拟' : '演示完成'
}
export function retryDemoTask(task) {
  if (task.status === '已取消') return
  task.targets.filter(t => t.state === '演示失败').forEach(t => { t.state = '待模拟'; t.reason = '' })
  task.status = task.targets.some(t => t.state === '待模拟') ? '待模拟' : task.status
}
export function countdownDays(date, today = new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Shanghai' })) { return Math.round((Date.parse(`${date}T00:00:00Z`) - Date.parse(`${today}T00:00:00Z`)) / 86400000) }
