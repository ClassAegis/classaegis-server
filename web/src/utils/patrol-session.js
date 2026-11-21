import { seedRecords, validatePlan, watermarkText } from './patrol.js'

export function createPatrolSession(demoMode = false) {
  return {
    records: demoMode ? seedRecords() : [], logs: [], runs: [],
    plans: demoMode ? [{ id: 'plan-example', name: '课堂常态巡视', roomIds: ['preview-0', 'preview-1'], days: [1, 2, 3, 4, 5], start: '08:30', end: '09:10', enabled: false, source: 'camera' }] : [],
  }
}
export function appendPatrolLog(session, row, at = Date.now()) {
  const entry = { ...row, id: crypto.randomUUID(), at, operator: '演示管理员', sample: true }
  session.logs.unshift(entry); session.logs = session.logs.slice(0, 200)
  return entry
}
export function appendPatrolRecord(session, row, at = Date.now()) {
  const entry = { ...row, id: crypto.randomUUID(), at, operator: '演示管理员', sample: true }
  session.records.unshift(entry); session.records = session.records.slice(0, 200)
  appendPatrolLog(session, entry, at)
  return entry
}
export function validateSessionPlan(plan, rooms, existing = []) {
  if (!plan || typeof plan.name !== 'string' || !Array.isArray(plan.roomIds) || !Array.isArray(plan.days)) return '请填写有效的巡视计划'
  const error = validatePlan(plan)
  if (error) return error
  if (plan.name.trim().length > 40) return '计划名称不能超过 40 个字符'
  if (existing.some(row => row.id !== plan.id && row.name.trim() === plan.name.trim())) return '计划名称已存在'
  if (new Set(plan.roomIds).size !== plan.roomIds.length || plan.roomIds.some(id => !rooms.some(room => room.id === id))) return '教室重复或已不存在，请重新选择'
  if (new Set(plan.days).size !== plan.days.length || plan.days.some(day => !Number.isInteger(day) || day < 1 || day > 7)) return '执行日应为周一至周日，且不能重复'
  if (!['camera', 'screen'].includes(plan.source)) return '请选择有效的画面来源'
  return ''
}
const schoolOffset = 8 * 60 * 60 * 1000
// The preview uses campus time (Asia/Shanghai), independent of the browser/host timezone.
export function nextPatrolOccurrences(plan, now = Date.now(), count = 3) {
  if (!plan || !Array.isArray(plan.days) || validatePlan(plan) || !plan.days.every(day => Number.isInteger(day) && day >= 1 && day <= 7) || !Number.isFinite(now)) return []
  const local = new Date(now + schoolOffset)
  const midnight = Date.UTC(local.getUTCFullYear(), local.getUTCMonth(), local.getUTCDate())
  const [hours, minutes] = plan.start.split(':').map(Number)
  const rows = []
  for (let day = 0; day < 28 && rows.length < Math.min(10, count); day++) {
    const date = new Date(midnight + day * 86400000)
    const at = date.getTime() + (hours * 60 + minutes) * 60000 - schoolOffset
    if (plan.days.includes(date.getUTCDay() || 7) && at > now) rows.push(at)
  }
  return rows
}
export function previewPatrolRun(plan, rooms, settings) {
  const invalid = validateSessionPlan(plan, rooms)
  const globalReason = invalid || (!settings.edge.connected ? '边缘服务未模拟接入' : !settings.edge.localStorage ? '边缘本地存储未启用' : '')
  return [...new Set(Array.isArray(plan?.roomIds) ? plan.roomIds : [])].map(id => {
    const room = rooms.find(item => item.id === id)
    const cameras = settings.cameras.filter(camera => camera.roomId === id)
    const reason = globalReason || (!room ? '教室不存在' : !room.online ? '设备离线' : plan.source === 'camera' && !cameras.length ? '未关联网络摄像头' : plan.source === 'camera' && !cameras.some(camera => camera.state === 'success') ? '摄像头未通过模拟检测' : '')
    return { roomId: id, roomName: room?.name || room?.sn || id, ready: !reason, reason, action: globalReason && !invalid ? 'edge' : reason.includes('摄像头') ? 'cameras' : '' }
  })
}
export function simulatePatrolRun(session, planId, rooms, settings, { demoMode = false, canWrite = false, requestId, now = Date.now() } = {}) {
  if (!demoMode || !canWrite) return { error: '当前环境不允许模拟执行' }
  if (!requestId) return { error: '缺少执行标识' }
  const previous = session.runs.find(run => run.id === requestId)
  if (previous) return previous.planId === planId ? { run: previous, duplicate: true } : { error: '执行标识已用于其他计划' }
  const plan = session.plans.find(row => row.id === planId)
  if (!plan || !plan.enabled) return { error: '请先启用演示计划' }
  const error = validateSessionPlan(plan, rooms)
  if (error) return { error }
  const targets = previewPatrolRun(plan, rooms, settings)
  if (!targets.some(row => row.ready)) return { error: '没有可模拟录制的教室，请先处理检查项' }
  const duration = (Number(plan.end.slice(0, 2)) * 60 + Number(plan.end.slice(3)) - Number(plan.start.slice(0, 2)) * 60 - Number(plan.start.slice(3))) * 60
  const run = {
    id: requestId, planId: plan.id, planName: plan.name, at: now, sample: true,
    source: plan.source, start: plan.start, end: plan.end, duration, targets,
    retention: settings.recording.retention, quality: settings.edge.maxQuality,
    watermark: watermarkText(settings.watermark, '演示管理员', plan.name, now),
    success: targets.filter(row => row.ready).length, skipped: targets.filter(row => !row.ready).length,
  }
  session.runs.unshift(run); session.runs = session.runs.slice(0, 100)
  for (const target of targets) {
    const entry = { roomId: target.roomId, roomName: target.roomName, planId: plan.id, planName: plan.name, runId: run.id, source: run.source }
    if (target.ready) appendPatrolRecord(session, { ...entry, type: '巡视录制', content: `计划“${plan.name}”模拟 ${plan.start}—${plan.end} 的录制结果；未生成视频文件。`, duration, retention: run.retention, quality: run.quality, watermark: run.watermark }, now)
    else appendPatrolLog(session, { ...entry, type: '计划跳过', content: `计划“${plan.name}”跳过：${target.reason}。` }, now)
  }
  return { run, duplicate: false }
}
export function filterPatrolRecords(rows, { query = '', type = '', roomId = '', planId = '', origin = '', dates = [] } = {}) {
  const needle = query.trim().toLowerCase()
  // Date-picker values represent selected calendar days; apply campus day boundaries.
  const midnight = value => { const date = new Date(value); return Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()) - schoolOffset }
  const start = dates?.[0] ? midnight(dates[0]) : -Infinity
  const end = dates?.[1] ? midnight(dates[1]) + 86400000 - 1 : Infinity
  return rows.filter(row => (!type || row.type === type) && (!roomId || row.roomId === roomId)
    && (!planId || row.planId === planId) && (!origin || (origin === 'plan' ? !!row.planId : !row.planId))
    && `${row.roomName || ''} ${row.operator || ''} ${row.content || ''} ${row.planName || ''}`.toLowerCase().includes(needle)
    && row.at >= start && row.at <= end)
}
export const campusTime = at => new Date(at).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
