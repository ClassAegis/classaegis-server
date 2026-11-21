export const notificationModes = [
  ['normal', '普通窗口'], ['toast', '系统通知'], ['marquee', '滚动字幕'],
  ['typewriter', '逐字显示'], ['blink', '闪烁提醒'], ['fullscreen', '全屏通知'],
]
export const labels = {
  PENDING: '待接收', RECEIVED: '设备已接收', SUBMITTED: '已交系统通知', DISPLAYED: '已显示',
  ACKNOWLEDGED: '人工确认', DISMISSED: '已关闭', CLOSED: '已结束', EXPIRED: '已过期', FAILED: '失败',
  DELIVERED: '已投递', EXECUTING: '执行中', SUCCESS: '执行成功', APPLIED: '已对齐', DRIFTED: '存在偏差',
  NORMAL: '普通', IMPORTANT: '重要', URGENT: '紧急',
}
export const label = value => labels[value] || value || '—'
export const tone = value => ({ ACKNOWLEDGED: 'success', APPLIED: 'success', SUCCESS: 'success', FAILED: 'danger', DRIFTED: 'warning', EXPIRED: 'warning', PENDING: 'info', DISPLAYED: 'primary', URGENT: 'danger', IMPORTANT: 'warning' }[value] || 'info')
export const modeLabel = value => notificationModes.find(([mode]) => mode === value)?.[1] || value
export function normalize(value) {
  if (Array.isArray(value)) return value.map(normalize)
  if (value && typeof value === 'object') return Object.fromEntries(Object.entries(value).map(([key, item]) => [key.replace(/_([a-z])/g, (_, char) => char.toUpperCase()), normalize(item)]))
  return value
}
export function parseObject(value) {
  if (typeof value !== 'string') return value || {}
  try { return JSON.parse(value) } catch { return {} }
}
export const pretty = value => JSON.stringify(value || {}, null, 2)
export function supports(device, capability) { return !capability || parseObject(device.capabilities).includes?.(capability) === true }
export function validateNotification(form, deviceIds) {
  if (!deviceIds.length || deviceIds.length > 100) throw new Error('请选择 1～100 台设备')
  for (const [key, max, name] of [['title', 120, '标题'], ['body', 4000, '正文']]) {
    if (!form[key]?.trim() || [...form[key]].length > max || form[key].includes('\0')) throw new Error(`${name}需为 1～${max} 个字符，且不能包含空字符`)
  }
  if (!notificationModes.some(([mode]) => mode === form.mode)) throw new Error('请选择显示方式')
  if (!['NORMAL', 'IMPORTANT', 'URGENT'].includes(form.priority)) throw new Error('请选择通知级别')
  if (!Number.isInteger(form.ttlSeconds) || form.ttlSeconds < 1 || form.ttlSeconds > 300) throw new Error('显示时长需为 1～300 秒')
  if (!Number.isInteger(form.expiresMinutes) || form.expiresMinutes < 1 || form.expiresMinutes > 1440) throw new Error('有效期需为 1～1440 分钟')
}
export function buildConfigPatch(form) {
  const patch = {}, audio = {}, notifications = {}
  if (form.volumeEnabled) {
    if (!Number.isInteger(form.volume) || form.volume < 0 || form.volume > 100) throw new Error('音量需为 0～100 的整数')
    audio.volume = form.volume
  }
  if (form.mutedEnabled) audio.muted = Boolean(form.muted)
  if (form.modeEnabled) notifications.defaultMode = form.defaultMode
  if (form.ttlEnabled) {
    if (!Number.isInteger(form.ttlSeconds) || form.ttlSeconds < 1 || form.ttlSeconds > 300) throw new Error('通知时长需为 1～300 秒')
    notifications.ttlSeconds = form.ttlSeconds
  }
  if (form.quietEnabled) {
    if (!form.timeZone?.trim()) throw new Error('请输入时区')
    try { new Intl.DateTimeFormat('zh-CN', { timeZone: form.timeZone }) } catch { throw new Error('时区无效，例如 Asia/Shanghai') }
    if (form.quietHours.length > 12) throw new Error('静默时段最多 12 组')
    const time = /^([01]\d|2[0-3]):[0-5]\d$/
    if (form.quietHours.some(row => !time.test(row.start) || !time.test(row.end) || row.start === row.end)) throw new Error('请填写有效时段，开始与结束不能相同')
    notifications.timeZone = form.timeZone
    notifications.quietHours = form.quietHours.map(({ start, end }) => ({ start, end }))
  }
  if (Object.keys(audio).length) patch.audio = audio
  if (Object.keys(notifications).length) patch.notifications = notifications
  if (!Object.keys(patch).length) throw new Error('请至少勾选一项要修改的配置')
  return patch
}
const configNames = { 'audio.volume': '音量', 'audio.muted': '静音', 'notifications.defaultMode': '通知显示方式', 'notifications.ttlSeconds': '通知时长', 'notifications.timeZone': '时区', 'notifications.quietHours': '静默时段' }
export function configValue(key, value) {
  if (value === undefined) return '未配置'
  if (key.endsWith('muted')) return value ? '开启' : '关闭'
  if (key.endsWith('volume')) return `${value}%`
  if (key.endsWith('ttlSeconds')) return `${value} 秒`
  if (key.endsWith('defaultMode')) return modeLabel(value)
  if (key.endsWith('quietHours')) return value.length ? value.map(row => `${row.start}–${row.end}`).join('、') : '无静默时段'
  return String(value)
}
export function configDiff(before = {}, after = {}, changedOnly = false) {
  return Object.entries(configNames).flatMap(([key, name]) => {
    const [section, field] = key.split('.'), left = before?.[section]?.[field], right = after?.[section]?.[field]
    if (left === undefined && right === undefined) return []
    const changed = JSON.stringify(left) !== JSON.stringify(right)
    if (changedOnly && !changed) return []
    return [{ key, name, before: configValue(key, left), after: configValue(key, right), changed }]
  })
}
export function errorMessage(error) {
  return ({ E_QUIET_HOURS: '目标设备处于静默时段，需要明确确认后才能发送。', E_CAPABILITY_REQUIRED: '设备尚未声明所需能力，请更新客户端并等待心跳。', E_RATE_LIMIT: '该设备一分钟内已发起过诊断，请稍后再试。', E_SCOPE_DENIED: '当前账号没有此操作权限。' })[error.code] || error.message || '请求失败，请重试'
}
