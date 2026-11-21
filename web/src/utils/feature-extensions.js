import { normalize } from './campus.js'

export const featureNames = { desktop: '桌面与课堂锁屏', exit: '宣传退出认证', popup: '高级弹窗拦截', software: '软件维护', risk: 'AI 风险与通知', eyecare: '护眼与休息', usb: 'USB 提醒', network: '网络探测目标' }
export const categoryNames = { sexual: '色情', violence: '暴力', weapons: '武器', drugs: '违禁品', gambling: '赌博', game: '游戏', extremism: '极端内容', 'self-harm': '自伤', fraud: '欺诈', other: '其他' }
export const actionNames = { POLICY_APPLY: '策略下发', SOFTWARE_INVENTORY: '采集软件清单', SOFTWARE_UNINSTALL: '卸载软件', SOFTWARE_DISABLE: '软件运行限制', OS_ACTIVATE: '系统正版激活', NETWORK_PROBE: '网络质量探测', POPUP_PICK_WINDOW: '点选拦截窗口' }
export const statusNames = { PENDING: '等待设备', DELIVERED: '已投递', EXECUTING: '执行中', SUCCESS: '设备报告成功', FAILED: '执行失败', EXPIRED: '已过期', APPROVED: '已批准', DENIED: '已拒绝', CONSUMED: '已核销', CONFIRMED: '确认风险', FALSE_POSITIVE: '误报', IGNORED: '已忽略' }
export const levelNames = { LOW: '低风险', MEDIUM: '中风险', HIGH: '高风险' }
export const capabilityFor = (action, feature = '') => ({ POLICY_APPLY: `extensions.policy.${feature}.v1`, SOFTWARE_INVENTORY: 'extensions.software.inventory.v1', SOFTWARE_UNINSTALL: 'extensions.software.uninstall.v1', SOFTWARE_DISABLE: 'extensions.software.disable.v1', OS_ACTIVATE: 'extensions.os.activate.v1', NETWORK_PROBE: 'extensions.network.probe.v1', POPUP_PICK_WINDOW: 'extensions.popup.pick.v1' }[action])
export const copyFeature = value => JSON.parse(JSON.stringify(value))
export function decodeFeatures(value) {
  const v = normalize(value)
  const decode = item => {
    if (Array.isArray(item)) return item.map(decode)
    if (!item || typeof item !== 'object') return item
    return Object.fromEntries(Object.entries(item).map(([key, data]) => {
      if (['config', 'deviceIds', 'apps', 'body', 'appointments', 'roomIds', 'actions', 'result', 'error'].includes(key) && typeof data === 'string') {
        try { return [key, JSON.parse(data)] } catch { return [key, data] }
      }
      return [key, decode(data)]
    }))
  }
  return decode(v)
}
export function featureDefaults(feature) {
  return copyFeature({
    desktop: { assistantVisible: true, breakLock: false, disablePasswordUnlock: true, lockWallpaperId: '' },
    exit: { requireIdentity: true, maxSessionMinutes: 10 },
    popup: { pickWindow: true, screenshotFilter: false, screenshotTemplateIds: [], superBlock: false, superBlockUntil: 0, whiteWindows: [], aiRecognition: false, confidence: 90 },
    software: { autoUpdate: false, maintenanceStart: '18:00', maintenanceEnd: '20:00', allowUninstall: false, requireSigned: true, allowedAppIds: [] },
    risk: { avoidLessons: true, sampleSeconds: 30, verifySamples: 3, retentionDays: 30, categories: ['game'], threshold: 85, recipients: { LOW: [], MEDIUM: [], HIGH: [] }, responses: { LOW: ['NOTIFY'], MEDIUM: ['NOTIFY', 'TTS'], HIGH: ['NOTIFY', 'LOCK'] } },
    eyecare: { everyMinutes: 40, breakSeconds: 60, allowPause: true, pauseMaxMinutes: 5 },
    usb: { disconnectReminder: true, quietInLessons: true, hardwareModels: ['交互式一体机'] },
    network: { host: '', port: 5201, protocol: 'TCP', durationSeconds: 5, maxMbps: 10 },
  }[feature])
}
// 表单字段是具体设置，不提供可提交任意JSON或脚本的编辑器。
export const featureFields = {
  desktop: [['assistantVisible', '显示桌面助手', 'switch'], ['breakLock', '下课按钮锁屏', 'switch'], ['disablePasswordUnlock', '联网时禁止密码解锁', 'switch'], ['lockWallpaperId', '锁屏壁纸', 'asset']],
  exit: [['requireIdentity', '退出前验证身份', 'switch'], ['maxSessionMinutes', '批准后临时退出时长（分钟）', 'number', 1, 240]],
  popup: [['pickWindow', '允许点选窗口建立规则', 'switch'], ['screenshotFilter', '截图过滤顽固窗口', 'switch'], ['superBlock', '公开课超级拦截', 'switch'], ['superBlockUntil', '超级拦截结束时间', 'date'], ['whiteWindows', '允许的窗口（每行一个）', 'lines'], ['aiRecognition', 'AI 弹窗识别', 'switch'], ['confidence', '识别阈值（%）', 'number', 1, 100]],
  software: [['autoUpdate', '推荐软件自动更新', 'switch'], ['maintenanceStart', '维护开始时间', 'time'], ['maintenanceEnd', '维护结束时间', 'time'], ['allowUninstall', '允许受控卸载', 'switch'], ['requireSigned', '仅允许已验证签名的软件包', 'switch'], ['allowedAppIds', '教学软件白名单（每行一个标识）', 'lines']],
  risk: [['avoidLessons', '避开课表授课时间采样', 'switch'], ['sampleSeconds', '基础采样间隔（秒）', 'number', 1, 600], ['verifySamples', '密集复核次数', 'number', 1, 10], ['retentionDays', '留证天数', 'number', 1, 365], ['threshold', '识别阈值（%）', 'number', 1, 100]],
  eyecare: [['everyMinutes', '连续使用间隔（分钟）', 'number', 1, 180], ['breakSeconds', '休息时间（秒）', 'number', 10, 600], ['allowPause', '允许暂停倒计时', 'switch'], ['pauseMaxMinutes', '最长暂停（分钟）', 'number', 1, 30]],
  usb: [['disconnectReminder', '显示拔出提醒', 'switch'], ['quietInLessons', '授课时保持安静', 'switch'], ['hardwareModels', '适用硬件型号（每行一个）', 'lines']],
  network: [['host', '目标 IP 或主机名', 'text', 253], ['port', '端口', 'number', 1, 65535], ['protocol', '探测协议', 'protocol'], ['durationSeconds', '探测时长（秒）', 'number', 1, 30], ['maxMbps', '探测带宽上限（Mbps）', 'number', 1, 1000]],
}
export function policyPayload(form) {
  if (!form.name?.trim()) throw new Error('请填写策略名称')
  if (form.enabled && !form.deviceIds?.length) throw new Error('启用策略前请选择目标设备')
  if (form.feature === 'popup' && form.enabled && form.config.superBlock && form.config.superBlockUntil <= Date.now()) throw new Error('请设置未来的超级拦截结束时间')
  const body = { name: form.name.trim(), feature: form.feature, enabled: form.enabled, deviceIds: [...form.deviceIds], config: copyFeature(form.config) }
  if (form.id) body.revision = form.revision
  return body
}
export function createRequestIdentityStore() {
  const pending = new Map()
  return {
    body(key, data) { const fingerprint = `${key}:${JSON.stringify(data)}`; if (!pending.has(fingerprint)) pending.set(fingerprint, crypto.randomUUID()); return { ...data, requestId: pending.get(fingerprint) } },
    done(key, data) { pending.delete(`${key}:${JSON.stringify(data)}`) },
    clear() { pending.clear() },
  }
}
