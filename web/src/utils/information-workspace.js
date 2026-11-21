import { validDate, validTime, dayOfWeek } from './timetable.js'

export const assetKinds = { image: '图片', audio: '音频', video: '视频', url: '网址' }
export const issueKinds = { OFFLINE: '设备离线', DISK: '磁盘空间不足', MEMORY: '可用内存不足', NETWORK: '流量异常' }
export const issueStates = { OPEN: '待处理', CLAIMED: '处理中', RESOLVED: '已解决', IGNORED: '已忽略' }
export const reportSections = { usage: '使用情况', software: '软件与网址', health: '健康与异常', energy: '节能建议', traffic: '网络流量' }
export const clone = value => JSON.parse(JSON.stringify(value))
const uid = () => crypto.randomUUID()
const finite = (n, min, max) => typeof n === 'number' && Number.isFinite(n) && n >= min && n <= max
const int = (n, min, max) => Number.isInteger(n) && finite(n, min, max)
export const campusDate = (now = Date.now()) => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(now)
export const shiftDate = (date, days) => new Date(Date.parse(`${date}T00:00:00Z`) + days * 86400000).toISOString().slice(0, 10)
export const recentRange = (days = 7, now = Date.now()) => [shiftDate(campusDate(now), -days), shiftDate(campusDate(now), -1)]
export function previousWeek(now = Date.now()) {
  const today = campusDate(now), monday = shiftDate(today, 1 - dayOfWeek(today))
  return [shiftDate(monday, -7), shiftDate(monday, -1)]
}
export const formatHours = minutes => `${(minutes / 60).toFixed(1)} 小时`
export function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes < 0) return '—'
  if (bytes >= 1024 ** 3) return `${(bytes / 1024 ** 3).toFixed(2)} GiB`
  if (bytes >= 1024 ** 2) return `${(bytes / 1024 ** 2).toFixed(1)} MiB`
  return `${(bytes / 1024).toFixed(1)} KiB`
}
export const mbpsToBytes = (mbps, seconds) => mbps * 1000000 / 8 * seconds
export function csvText(headers, rows) {
  const cell = v => `"${String(v ?? '').replace(/^[=+\-@\t\r]/, "'$&").replaceAll('"', '""')}"`
  return '\ufeff' + [headers, ...rows].map(row => row.map(cell).join(',')).join('\r\n')
}

function seedUsage(rooms, now) {
  const today = campusDate(now)
  return Array.from({ length: 28 }, (_, day) => {
    const date = shiftDate(today, day - 28), weekend = dayOfWeek(date) >= 6
    return rooms.map((room, i) => {
      const onMinutes = weekend ? 35 + (i * 17 + day * 7) % 150 : 360 + (i * 17 + day * 11) % 220
      const activeMinutes = Math.floor(onMinutes * (weekend ? .35 : .61 + i % 4 * .06))
      const appTotal = Math.floor(activeMinutes * .9)
      return { date, deviceId: room.id, onMinutes, activeMinutes,
        apps: [ { name: '希沃白板', category: '教学', minutes: Math.floor(appTotal * .58), launches: 3 + i % 6 }, { name: 'WPS Office', category: '办公', minutes: Math.floor(appTotal * .27), launches: 1 + i % 4 }, { name: '浏览器', category: '辅助教学', minutes: appTotal - Math.floor(appTotal * .58) - Math.floor(appTotal * .27), launches: 2 + i % 3 } ],
        sites: [ { name: '国家中小学智慧教育平台', domain: 'basic.smartedu.cn', visits: 6 + (i + day) % 13, minutes: 15 + (i * 3 + day) % 35 }, { name: '校园资源库', domain: 'resources.school.example', visits: 3 + (i + day) % 8, minutes: 10 + (i + day) % 14 } ],
        downBytes: mbpsToBytes(1 + (i + day) % 9 / 3, onMinutes * 60), upBytes: mbpsToBytes(.2 + (i + day) % 5 / 8, onMinutes * 60), sample: true }
    })
  }).flat()
}
export function createInformationWorkspace(demo = false, rooms = [], now = Date.now()) {
  const today = campusDate(now), ids = rooms.slice(0, 4).map(r => r.id)
  const schedule = { startDate: today, endDate: shiftDate(today, 30), days: [1,2,3,4,5], start: '12:00', end: '13:30', deviceIds: ids }
  const state = {
    generatedAt: now,
    assets: demo ? [
      { id:'asset-welcome', name:'校园 · 向光而行', kind:'image', url:'/demo/information/welcome.svg', origin:'builtin', size:0 },
      { id:'asset-safety', name:'课间安全提醒', kind:'image', url:'/demo/information/safety.svg', origin:'builtin', size:0 },
      { id:'asset-chime', name:'课间提示音（合成样例）', kind:'audio', url:'/demo/information/chime.wav', origin:'builtin', duration:2, size:0 },
      { id:'asset-web', name:'国家中小学智慧教育平台', kind:'url', url:'https://basic.smartedu.cn', origin:'url', size:0 },
    ] : [],
    programs: demo ? [{ id:'program-noon', name:'午间校园广播', ...clone(schedule), scene:'break', loops:2, volume:45, items:[{ assetId:'asset-welcome', seconds:15 },{ assetId:'asset-chime', seconds:2 },{ assetId:'asset-safety', seconds:15 }], enabled:true }] : [],
    displayPolicies: demo ? [{ id:'display-reading', name:'午间阅读屏保', ...clone(schedule), mode:'screensaver', assetIds:['asset-welcome','asset-safety'], interval:20, idleMinutes:10, fit:'contain', enabled:true }] : [],
    publishRuns: [], liveSessions: [], usage:demo ? seedUsage(rooms,now) : [],
    healthRules: { diskMiB:2048, memoryMiB:512, offlineMinutes:3 }, healthIssues: [],
    reportSettings: { enabled:false, day:1, time:'08:30', sections:Object.keys(reportSections) }, reports: [],
    trafficSettings: { downMbps:50, upMbps:20 }, trafficTick:0, trafficAt:now,
    bandwidthRules: demo && ids.length ? [{ id:'bandwidth-after-school', name:'课后带宽管理', ...clone(schedule), deviceIds:rooms.slice(0,6).map(r=>r.id), start:'16:00', end:'18:00', downMbps:20, upMbps:5, enabled:true }] : [], bandwidthEvents: [],
  }
  if (demo) {
    evaluateHealth(state, rooms, now)
    evaluateTraffic(state, rooms, now)
    const period = previousWeek(now)
    if (state.usage.length) state.reports.push(makeReport(state, rooms, period, Object.keys(reportSections), now))
  }
  return state
}
export function releaseInformationMedia(state) {
  state.assets.filter(a => a.origin === 'local').forEach(a => URL.revokeObjectURL(a.url))
}
export function safeWebsite(value) {
  try { const u = new URL(value); return ['https:','http:'].includes(u.protocol) && !u.username && !u.password && !!u.hostname } catch { return false }
}
export function validateAsset(asset) {
  if (!asset.name?.trim() || asset.name.trim().length > 80) return '素材名称须为 1—80 个字符'
  if (!assetKinds[asset.kind]) return '素材类型无效'
  if (asset.kind === 'url' && !safeWebsite(asset.url)) return '网址须为 HTTP/HTTPS 地址，不能包含用户名或密码'
  if (asset.kind !== 'url' && !asset.url) return '请载入可预览的媒体文件'
  return ''
}
export function assetInUse(state, id) {
  return state.programs.some(p => p.items.some(i => i.assetId === id)) || state.displayPolicies.some(p => p.assetIds.includes(id)) || state.publishRuns.some(r => r.assetIds.includes(id)) || state.liveSessions.some(s => s.assetId === id)
}
export function validateTargets(ids, rooms) {
  return !Array.isArray(ids) || ids.length < 1 || ids.length > 100 || new Set(ids).size !== ids.length || ids.some(id => !rooms.some(r => r.id === id)) ? '请选择 1—100 台不重复且存在的设备' : ''
}
export function validateSchedule(value, rooms) {
  if (typeof value.enabled !== 'boolean') return '启用状态无效'
  const targetError = validateTargets(value.deviceIds, rooms); if (targetError) return targetError
  if (!validDate(value.startDate) || !validDate(value.endDate) || value.startDate > value.endDate) return '请选择有效且顺序正确的生效日期'
  if (!validTime(value.start) || !validTime(value.end) || value.start >= value.end) return '起止时段须在同一天，结束时间应晚于开始时间'
  if (!Array.isArray(value.days) || !value.days.length || new Set(value.days).size !== value.days.length || value.days.some(d => !int(d,1,7))) return '请至少选择一个有效执行日'
  if (!value.days.some(d => {
    for (let i = 0; i < Math.min(7, (Date.parse(value.endDate) - Date.parse(value.startDate)) / 86400000 + 1); i++) if (dayOfWeek(shiftDate(value.startDate, i)) === d) return true
    return false
  })) return '生效日期内没有所选执行日'
  return ''
}
const validName = value => value.name?.trim() && value.name.trim().length <= 60 ? '' : '名称须为 1—60 个字符'
export function validateProgram(value, state, rooms) {
  const error = validName(value) || validateSchedule(value, rooms); if (error) return error
  if (!['break','normal'].includes(value.scene) || !int(value.loops,1,50) || !int(value.volume,0,100)) return '请检查广播场景、循环次数与音量'
  if (!Array.isArray(value.items) || !value.items.length || value.items.length > 30) return '节目单须包含 1—30 项素材'
  if (value.items.some(i => !state.assets.some(a => a.id === i.assetId) || !int(i.seconds,1,3600))) return '请检查节目素材及播放时长（1—3600 秒）'
  if (programSeconds(value) > 86400) return '节目循环总时长不能超过 24 小时'
  return ''
}
export const programSeconds = program => program.items.reduce((sum, i) => sum + Number(i.seconds || 0),0) * program.loops
export function validateDisplayPolicy(value, state, rooms) {
  const error = validName(value) || validateSchedule(value,rooms); if (error) return error
  if (!['wallpaper','screensaver'].includes(value.mode) || !['cover','contain'].includes(value.fit)) return '显示类型或缩放方式无效'
  if (!value.assetIds?.length || value.assetIds.length > 20 || new Set(value.assetIds).size !== value.assetIds.length || value.assetIds.some(id => !state.assets.some(a => a.id === id && a.kind === 'image'))) return '请选择 1—20 张不重复的图片'
  if (!int(value.interval,5,3600) || !int(value.idleMinutes,1,240)) return '轮播间隔应为 5—3600 秒，空闲阈值应为 1—240 分钟'
  return ''
}
export function saveInformationEntity(kind, value, state, rooms) {
  const validator = { programs:validateProgram, displayPolicies:validateDisplayPolicy, bandwidthRules:validateBandwidthRule }[kind]
  if (!validator) return '不支持的设置类型'
  const error = validator(value,state,rooms); if (error) return error
  if (value.id && !state[kind].some(r => r.id === value.id)) return '记录已不存在，请重新打开'
  if (!value.id && state[kind].length >= 100) return '本次会话最多保存 100 条设置'
  const saved = { ...clone(value), name:value.name.trim(), id:value.id || uid() }, index = state[kind].findIndex(r => r.id === saved.id)
  if (index < 0) state[kind].unshift(saved); else state[kind][index] = saved
  return ''
}
export function simulatePublish(state, kind, value, rooms, now = Date.now()) {
  const validator = kind === 'program' ? validateProgram : kind === 'display' ? validateDisplayPolicy : null
  if (!validator) throw new Error('不支持的发布类型')
  const error = validator(value,state,rooms); if (error) throw new Error(error)
  if (!value.enabled) throw new Error('请先启用此设置')
  if (state.publishRuns.length >= 100) throw new Error('本次会话发布记录已达 100 条上限')
  const run = { id:uid(), kind, name:value.name, sourceId:value.id, at:now, snapshot:clone(value), assetIds: kind === 'program' ? value.items.map(i => i.assetId) : [...value.assetIds],
    targets:value.deviceIds.map(id => { const room = rooms.find(r => r.id === id); return { deviceId:id, name:room.name || room.sn, state:room.online ? '模拟已接收' : '离线跳过' } }) }
  state.publishRuns.unshift(run); return run
}
export function checkBroadcast(value, state, rooms) {
  return [
    { name:'接收设备', ok:!validateTargets(value.deviceIds,rooms), detail:validateTargets(value.deviceIds,rooms) || `${value.deviceIds.length} 台设备，在线 ${rooms.filter(r => r.online && value.deviceIds.includes(r.id)).length} 台` },
    { name:'直播来源', ok:['desktop','camera','media'].includes(value.source) && (value.source !== 'media' || state.assets.some(a => a.id === value.assetId && ['audio','video'].includes(a.kind))), detail:value.source === 'media' ? '须选择音频或视频素材' : '桌面与摄像头采用示意画面，不申请硬件权限' },
    { name:'目标可用性', ok:Array.isArray(value.deviceIds) && rooms.some(r => r.online && value.deviceIds.includes(r.id)), detail:'至少一台示例接收设备在线；离线设备会跳过' },
    { name:'会话互斥', ok:!state.liveSessions.some(s => s.status === 'RUNNING' && s.deviceIds.some(id => value.deviceIds?.includes(id))), detail:'接收设备不能同时加入两场直播演示' },
    { name:'编码配置', ok:['720p','1080p'].includes(value.quality) && int(value.volume,0,100), detail:'720p / 1080p，音量 0—100；不代表真实编解码能力检测' },
  ]
}
export function startBroadcast(state, value, rooms, now = Date.now()) {
  const error = validName(value); if (error) throw new Error(error)
  const failed = checkBroadcast(value,state,rooms).find(c => !c.ok); if (failed) throw new Error(`${failed.name}：${failed.detail}`)
  if (state.liveSessions.length >= 100) throw new Error('会话记录已达上限')
  const session = { ...clone(value), id:uid(), status:'RUNNING', startedAt:now, endedAt:null, targets:value.deviceIds.map(id => ({ deviceId:id, name:rooms.find(r => r.id === id)?.name || id, state:rooms.find(r => r.id === id)?.online ? '模拟接收中' : '离线跳过' })) }
  state.liveSessions.unshift(session); return session
}
export function endBroadcast(state, id, now = Date.now()) {
  const session = state.liveSessions.find(s => s.id === id); if (!session || session.status === 'ENDED') return
  session.status = 'ENDED'; session.endedAt = now
  session.targets.filter(t => t.state === '模拟接收中').forEach(t => { t.state = '模拟已结束' })
}

export function filterUsage(state, { dates, deviceId = '', groupId = '' }, rooms) {
  if (!dates || dates.length !== 2 || dates.some(d => !validDate(d)) || dates[0] > dates[1]) return []
  const ids = new Set(rooms.filter(r => (!deviceId || r.id === deviceId) && (!groupId || r.groupId === groupId)).map(r => r.id))
  return state.usage.filter(r => r.date >= dates[0] && r.date <= dates[1] && ids.has(r.deviceId))
}
export function usageSummary(rows) {
  const onMinutes = rows.reduce((n,r) => n+r.onMinutes,0), activeMinutes = rows.reduce((n,r) => n+r.activeMinutes,0)
  return { onMinutes, activeMinutes, idleMinutes:onMinutes-activeMinutes, devices:new Set(rows.map(r => r.deviceId)).size, activeRate:onMinutes ? activeMinutes/onMinutes*100 : 0,
    downBytes:rows.reduce((n,r) => n+r.downBytes,0), upBytes:rows.reduce((n,r) => n+r.upBytes,0) }
}
export function aggregateUsage(rows, kind) {
  const map = new Map()
  for (const r of rows) for (const item of r[kind] || []) {
    const key = kind === 'apps' ? item.name : item.domain
    if (!map.has(key)) map.set(key,{ key, name:item.name, category:item.category || '', domain:item.domain || '', minutes:0, count:0, devices:new Set() })
    const target = map.get(key); target.minutes += item.minutes; target.count += kind === 'apps' ? item.launches : item.visits; target.devices.add(r.deviceId)
  }
  return [...map.values()].map(row => ({ ...row, devices:row.devices.size })).sort((a,b) => b.minutes-a.minutes)
}
export function deviceUsage(rows, rooms) {
  return rooms.map(room => ({ ...room, ...usageSummary(rows.filter(r => r.deviceId === room.id)) })).filter(row => row.devices).sort((a,b) => b.activeMinutes-a.activeMinutes)
}
export function dailyUsage(rows) {
  const dates = [...new Set(rows.map(r => r.date))].sort()
  return dates.map(date => ({ date, ...usageSummary(rows.filter(r => r.date === date)) }))
}

export function deviceHealth(rooms, rules) {
  return rooms.map((room,i) => {
    const diskMiB = i % 7 === 1 ? 900 : 8192 + i * 1024, memoryMiB = i % 9 === 2 ? 300 : 1024 + i * 80
    const heartbeatMinutes = room.online ? (i % 11 === 0 ? 4 : 0.5) : 10+i
    const findings = []
    if (!room.online || heartbeatMinutes > rules.offlineMinutes) findings.push('OFFLINE')
    const metricsAvailable=room.online && heartbeatMinutes <= rules.offlineMinutes
    if (metricsAvailable && diskMiB < rules.diskMiB) findings.push('DISK')
    if (metricsAvailable && memoryMiB < rules.memoryMiB) findings.push('MEMORY')
    return { ...room, diskMiB, memoryMiB, heartbeatMinutes, metricsAvailable, findings, score:Math.max(0,100-findings.reduce((n,code) => n+({ OFFLINE:30,DISK:25,MEMORY:15 }[code] || 0),0)) }
  })
}
export function validateHealthRules(value) { return int(value.diskMiB,256,65536) && int(value.memoryMiB,128,16384) && int(value.offlineMinutes,1,60) ? '' : '磁盘应为 256—65536 MiB，内存 128—16384 MiB，离线阈值 1—60 分钟' }
export function evaluateHealth(state, rooms, now = Date.now()) {
  const metrics = deviceHealth(rooms,state.healthRules), seen = new Set()
  for (const room of metrics) for (const code of room.findings) {
    const key = `${room.id}:${code}`; seen.add(key)
    const existing = state.healthIssues.find(i => i.deviceId === room.id && i.code === code && i.state !== 'RESOLVED')
    if (existing) { existing.lastSeenAt=now; continue }
    state.healthIssues.unshift({ id:uid(), deviceId:room.id, deviceName:room.name || room.sn, code, severity:code === 'OFFLINE' ? '严重' : '提醒', state:'OPEN', openedAt:now, lastSeenAt:now, events:[{ id:uid(), at:now, action:'示例规则发现', note:issueKinds[code], actor:'演示评估' }] })
  }
  for (const issue of state.healthIssues.filter(i => i.code !== 'NETWORK' && i.state !== 'RESOLVED')) if (!seen.has(`${issue.deviceId}:${issue.code}`)) {
    if (['DISK','MEMORY'].includes(issue.code) && !metrics.find(r => r.id === issue.deviceId)?.metricsAvailable) continue
    issue.state='RESOLVED'; issue.events.push({ id:uid(), at:now, action:'示例指标恢复', note:'根据本次示例评估关闭', actor:'演示评估' })
  }
  return metrics
}
export function transitionIssue(state, id, action, note, now = Date.now()) {
  const issue = state.healthIssues.find(i => i.id === id)
  if (!issue || !['CLAIMED','RESOLVED','IGNORED'].includes(action) || !['OPEN','CLAIMED'].includes(issue.state) || issue.state === action) return '此状态不能执行该操作'
  if (!note?.trim() || note.trim().length > 500) return '请填写 1—500 字处理说明'
  issue.state=action; issue.events.push({ id:uid(), at:now, action:issueStates[action], note:note.trim(), actor:'演示管理员' }); return ''
}

export function validateReportSettings(value) {
  return typeof value.enabled === 'boolean' && int(value.day,1,7) && validTime(value.time) && Array.isArray(value.sections) && value.sections.length > 0 && new Set(value.sections).size === value.sections.length && value.sections.every(k => reportSections[k]) ? '' : '请检查生成日、时间和报告内容'
}
export function makeReport(state, rooms, dates, sections, now = Date.now()) {
  if (!dates || dates.length !== 2 || dates.some(d => !validDate(d)) || dates[0] > dates[1] || (Date.parse(dates[1])-Date.parse(dates[0]))/86400000 !== 6 || dates[1] >= campusDate(now)) throw new Error('请选择已结束的连续 7 个校园自然日')
  if (!Array.isArray(sections) || !sections.length || sections.some(k => !reportSections[k])) throw new Error('请选择报告内容')
  const rows = filterUsage(state,{ dates },rooms)
  if (new Set(rows.map(r=>r.date)).size !== 7) throw new Error('此周期样例不足 7 天，请选择最近 28 天内的完整周期')
  const summary = usageSummary(rows), health = state.healthIssues.filter(i => campusDate(i.openedAt) >= dates[0] && campusDate(i.openedAt) <= dates[1])
  return { id:uid(), name:`校园运行周报 · ${dates[0]}—${dates[1]}`, dates:[...dates], sections:[...sections], at:now, summary, days:dailyUsage(rows), apps:aggregateUsage(rows,'apps'), sites:aggregateUsage(rows,'sites'),
    health: { total:health.length, unresolved:health.filter(i => ['OPEN','CLAIMED'].includes(i.state)).length },
    suggestions:[`示例空闲时长 ${formatHours(summary.idleMinutes)}，建议核对课后关机时段。`, '优先检查重复离线教室，结合校内排课确定是否需要持续开机。'], sample:true }
}
export function generateReport(state, rooms, dates, sections, now = Date.now()) {
  if(!Array.isArray(sections)) throw new Error('请选择报告内容')
  const signature = [...sections].sort().join(',')
  const existing = state.reports.find(r => r.dates.join() === dates?.join() && [...r.sections].sort().join(',') === signature)
  if (existing) return existing
  if (state.reports.length >= 100) throw new Error('本次会话报告已达上限')
  const report = makeReport(state,rooms,dates,sections,now); state.reports.unshift(report); return report
}
export function reportText(report) {
  const lines = [report.name,'前端演示 · 样例数据，非真实采集；设备时长为逐台累加。',`生成时间：${new Date(report.at).toISOString()}`,'']
  if (report.sections.includes('usage')) lines.push(`覆盖设备 ${report.summary.devices} 台，开机 ${formatHours(report.summary.onMinutes)}，活跃 ${formatHours(report.summary.activeMinutes)}，活跃占比 ${report.summary.activeRate.toFixed(1)}%。`)
  if (report.sections.includes('software')) lines.push('软件排行：',...report.apps.map(a => `${a.name}：${formatHours(a.minutes)}，${a.count} 次启动，${a.devices} 台`),'网址排行：',...report.sites.map(s => `${s.name}（${s.domain}）：${s.count} 次访问`))
  if (report.sections.includes('health')) lines.push(`周期内新发现异常 ${report.health.total} 项，截至生成时未处理 ${report.health.unresolved} 项。`)
  if (report.sections.includes('energy')) lines.push('节能建议：',...report.suggestions)
  if (report.sections.includes('traffic')) lines.push(`累计下行 ${formatBytes(report.summary.downBytes)}，上行 ${formatBytes(report.summary.upBytes)}。`)
  return lines.join('\r\n')
}

export function trafficSnapshot(state, rooms) {
  return rooms.map((room,i) => {
    const downMbps = room.online ? Number((3 + (i * 7 + state.trafficTick * 3) % 64 + i % 3 / 10).toFixed(1)) : 0
    const upMbps = room.online ? Number((.4 + (i * 3 + state.trafficTick) % 24 / 2).toFixed(1)) : 0
    return { ...room, downMbps, upMbps, abnormal:downMbps > state.trafficSettings.downMbps || upMbps > state.trafficSettings.upMbps }
  }).sort((a,b) => b.downMbps-a.downMbps)
}
export function refreshTraffic(state, now = Date.now()) { state.trafficTick++; state.trafficAt=now }
export function validateTrafficSettings(value) { return finite(value.downMbps,1,10000) && finite(value.upMbps,1,10000) ? '' : '上下行告警阈值应为 1—10000 Mbps' }
export function evaluateTraffic(state, rooms, now = Date.now()) {
  for (const room of trafficSnapshot(state,rooms)) {
    const existing=state.healthIssues.find(i=>i.code==='NETWORK' && i.deviceId===room.id && i.state!=='RESOLVED')
    if (room.abnormal) {
      if(existing) { existing.lastSeenAt=now; continue }
      state.healthIssues.unshift({id:uid(),deviceId:room.id,deviceName:room.name || room.sn,code:'NETWORK',severity:'提醒',state:'OPEN',openedAt:now,lastSeenAt:now,events:[{id:uid(),at:now,action:'速率样例超过阈值',note:`下行 ${room.downMbps} Mbps / 上行 ${room.upMbps} Mbps`,actor:'演示评估'}]})
    } else if(existing && room.online) {
      existing.state='RESOLVED';existing.events.push({id:uid(),at:now,action:'速率样例恢复',note:'当前示例速率未超过阈值',actor:'演示评估'})
    }
  }
}
export function schedulesOverlap(a,b) {
  const start = a.startDate > b.startDate ? a.startDate : b.startDate, end = a.endDate < b.endDate ? a.endDate : b.endDate
  if (start > end || a.start >= b.end || b.start >= a.end || !a.deviceIds.some(id => b.deviceIds.includes(id))) return false
  for (let i=0;i<7 && shiftDate(start,i)<=end;i++) if (a.days.includes(dayOfWeek(shiftDate(start,i))) && b.days.includes(dayOfWeek(shiftDate(start,i)))) return true
  return false
}
export function validateBandwidthRule(value, state, rooms) {
  const error = validName(value) || validateSchedule(value,rooms); if (error) return error
  if (!finite(value.downMbps,.1,10000) || !finite(value.upMbps,.1,10000)) return '上下行带宽须为 0.1—10000 Mbps'
  if (value.enabled && state.bandwidthRules.some(r => r.id !== value.id && r.enabled && schedulesOverlap(value,r))) return '与已启用规则的设备、日期及执行时段重叠'
  if (value.id && state.bandwidthEvents.some(e => e.ruleId === value.id && e.state === 'APPLIED')) return '此规则存在模拟已应用设备，请先撤销后再修改'
  return ''
}
export function bandwidthDeleteReason(state, rule) { return state.bandwidthEvents.some(e => e.ruleId === rule.id && e.state === 'APPLIED') ? '存在模拟已应用设备，请先撤销' : '' }
export function simulateBandwidth(state, rule, rooms, revoke = false, now = Date.now()) {
  if (revoke) {
    const latest = state.bandwidthEvents.find(e => e.ruleId === rule.id && e.state === 'APPLIED')
    if (!latest) return null
    if(state.bandwidthEvents.length>=200) throw new Error('本次会话限速操作记录已达上限')
    const revoked=new Set(latest.revokedDeviceIds || [])
    const targets = latest.targets.map(t => ({ ...t, state:t.state === '模拟已应用' && !revoked.has(t.deviceId) ? (rooms.find(r=>r.id===t.deviceId)?.online ? '模拟已撤销':'离线待撤销') : '无需撤销' }))
    const pending=targets.some(t=>t.state==='离线待撤销')
    const event = { id:uid(), ruleId:rule.id, name:rule.name, action:'撤销', state:pending?'PENDING_REVOKE':'REVOKED', at:now, targets, snapshot:clone(latest.snapshot) }
    if(!pending) latest.state='REVOKED'
    latest.revokedDeviceIds=[...new Set([...revoked,...targets.filter(t=>t.state==='模拟已撤销').map(t=>t.deviceId)])]
    state.bandwidthEvents.unshift(event); return event
  }
  const error = validateBandwidthRule(rule,state,rooms); if (error) throw new Error(error)
  if (!rule.enabled) throw new Error('请先启用规则')
  if (state.bandwidthEvents.length >= 200) throw new Error('本次会话限速操作记录已达上限')
  const targets = rule.deviceIds.map(id => { const index=rooms.findIndex(r => r.id === id), room=rooms[index]; return { deviceId:id, name:room.name || room.sn, state:!room.online ? '离线跳过' : index % 6 === 5 ? '能力不支持（示例）' : '模拟已应用' } })
  const event = { id:uid(), ruleId:rule.id, name:rule.name, action:'应用', state:targets.some(t => t.state === '模拟已应用') ? 'APPLIED' : 'SKIPPED', at:now, targets, snapshot:clone(rule) }
  state.bandwidthEvents.unshift(event); return event
}
