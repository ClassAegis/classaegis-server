import { sampleDevices } from '../components/campus/fixtures.js'

export const smartPages = [
  { id: 'automation', number: 45, label: '条件自动化', description: '把条件、提醒与延时动作串起来，先预览，再启用。', group: '教学与计划' },
  { id: 'policy-history', number: 46, label: '策略冲突与版本', description: '查看设置冲突与版本差异，恢复为新的配置版本。', group: '终端策略' },
  { id: 'work-orders', number: 47, label: '报修工单', description: '从教室报修到派单、处理和回访，留下完整记录。', group: '设备运维' },
  { id: 'school-calendar', number: 48, label: '校历与调休', description: '统一安排假期、补课、考试与临时作息。', group: '教学与计划' },
  { id: 'preflight', number: 49, label: '课前自检', description: '按检查清单找出需要关注的设备，为上课做好准备。', group: '设备运维' },
  { id: 'asset-lifecycle', number: 50, label: '资产生命周期', description: '从采购到维修与报废，管理设备的每一个阶段。', group: '设备运维' },
  { id: 'resource-cache', number: 51, label: '校内资源缓存', description: '按内容去重，安排下载窗口与传输预算。', group: '系统管理' },
  { id: 'identity', number: 53, label: '校园统一登录', description: '准备校内身份源与账号映射，保留管理员应急入口。', group: '系统管理' },
  { id: 'approvals', number: 54, label: '批量操作审批', description: '先确认影响范围，再审批与执行，过程可追溯。', group: '系统管理' },
]
export const clone = value => JSON.parse(JSON.stringify(value))
export const uid = () => crypto.randomUUID()
export const dayString = (date = new Date()) => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(date)
export const requireValue = (value, text) => { if (!value) throw new Error(text) }
export const validDay = v => /^\d{4}-\d{2}-\d{2}$/.test(v || '') && Number.isFinite(Date.parse(v)) && new Date(`${v}T00:00:00Z`).toISOString().slice(0, 10) === v
export const timeMinutes = v => /^([01]\d|2[0-3]):[0-5]\d$/.test(v || '') ? Number(v.slice(0,2)) * 60 + Number(v.slice(3)) : NaN
export function deviceSelection(ids, devices) {
  requireValue(ids?.length > 0 && ids.length <= 100 && new Set(ids).size === ids.length, '请选择 1—100 台设备，且不能重复')
  requireValue(ids.every(id => devices.some(d => d.id === id)), '选择中包含不可用设备，请重新选择')
}
export function createSmartWorkspace(demo) {
  const today = dayString(), now = Date.now()
  return {
    mode: demo ? 'demo' : 'unconnected', devices: demo ? clone(sampleDevices) : [], focusTicket: '',
    rules: demo ? [{ id: 'auto1', name: '放学后的教室节能', enabled: false, deviceIds: ['demo-d1','demo-d3'], idleMinutes: 20, delayMinutes: 5, action: 'shutdown', requireNoLesson: true, respectCalendar: true, message: '即将关闭教室设备，请保存文件。', revision: 1 }] : [], runs: [],
    calendar: demo ? [{ id: 'cal1', name: '教学安排示例', date: today, type: 'EXAM', sourceDay: 1, start: '08:00', end: '17:00', note: '示例考试日；不会修改已启用课表。' }] : [],
    tickets: demo ? [{ id: 'WO-DEMO-001', deviceId: 'demo-d2', title: '教室扬声器没有声音', description: '课件播放时听不到声音，请检查输出设备。', priority: 'HIGH', state: 'NEW', assignee: '', reporter: '示例教师', createdAt: now - 3600000, photos: [], history: [{ at: now - 3600000, actor: '示例教师', text: '提交报修' }] }] : [],
    policies: demo ? [{ id: 'pol1', name: '课后节能设置', revisions: [{ version: 1, at: now - 86400000, config: { action: 'lock', start: '18:00', end: '22:00', deviceIds: ['demo-d1'] }, note: '首次保存' }, { version: 2, at: now, config: { action: 'shutdown', start: '18:30', end: '22:00', deviceIds: ['demo-d1','demo-d2'] }, note: '延后到放学后执行' }] }, { id: 'pol2', name: '晚间直播演示', revisions: [{ version: 1, at: now, config: { action: 'broadcast', start: '19:00', end: '20:00', deviceIds: ['demo-d1'] }, note: '直播占用时段示例' }] }] : [],
    preflight: { name: '课前基础检查', deviceIds: demo ? ['demo-d1','demo-d2','demo-d3'] : [], diskMin: 10, latencyMax: 100, audio: true, network: true, disk: true, client: true }, checks: [],
    telemetry: demo ? { 'demo-d1': { diskGB: 34, latencyMs: 12, audio: true, client: true }, 'demo-d2': { diskGB: 6, latencyMs: 160, audio: false, client: true } } : {},
    assets: demo ? sampleDevices.map((d,i) => ({ id: d.id, purchasedAt: '2025-09-01', warrantyUntil: i === 2 ? '2026-09-01' : '2028-09-01', supplier: '示例供应商', cost: 0, state: 'IN_USE', history: [] })) : [],
    cache: [], cacheSettings: { quotaMB: 1024, maxMbps: 20, concurrency: 2, start: '18:00', end: '07:00', resume: true }, transfers: [],
    identity: { protocol: 'OIDC', name: '', issuer: '', clientId: '', redirectUri: '', server: '', baseDn: '', userField: 'uid', groupField: 'memberOf', role: 'AUDITOR', emergencyLogin: true }, identitySaved: null,
    approvals: [], approvalSettings: { threshold: 10, expiresHours: 24, forbidSelfApproval: true },
  }
}
export function validateCalendar(item, rows) {
  requireValue(item.name?.trim() && item.name.length <= 80, '请填写 1—80 字的安排名称')
  requireValue(validDay(item.date), '请选择有效日期')
  requireValue(['HOLIDAY','MAKEUP','EXAM','CUSTOM'].includes(item.type), '安排类型无效')
  requireValue(!rows.some(r => r.date === item.date && r.id !== item.id), '同一天已有安排，请编辑原记录')
  if (item.type === 'MAKEUP') requireValue(Number.isInteger(item.sourceDay) && item.sourceDay >= 1 && item.sourceDay <= 7, '请选择补课对应星期')
  if (['EXAM','CUSTOM'].includes(item.type)) requireValue(timeMinutes(item.start) < timeMinutes(item.end), '当天作息结束时间必须晚于开始时间')
  return { ...clone(item), name: item.name.trim() }
}
export function calendarDay(rows, date) {
  requireValue(validDay(date), '日期无效')
  const row = rows.find(r => r.date === date), weekday = new Date(`${date}T00:00:00Z`).getUTCDay() || 7
  return { date, weekday, teaching: row ? row.type !== 'HOLIDAY' : weekday <= 5, effectiveDay: row?.type === 'MAKEUP' ? row.sourceDay : weekday, override: row || null }
}
export function validateRule(row, devices) {
  requireValue(row.name?.trim() && row.name.length <= 80, '请填写 1—80 字的规则名称'); deviceSelection(row.deviceIds, devices)
  requireValue(['lock','shutdown'].includes(row.action), '动作无效')
  requireValue(Number.isInteger(row.idleMinutes) && row.idleMinutes >= 5 && row.idleMinutes <= 240, '空闲阈值须为 5—240 分钟')
  requireValue(Number.isInteger(row.delayMinutes) && row.delayMinutes >= 1 && row.delayMinutes <= 60, '提醒后的等待须为 1—60 分钟')
  requireValue(row.message?.trim() && row.message.length <= 240, '请填写不超过 240 字的提醒')
  return clone(row)
}
export function simulateRule(rule, devices, scenario, calendar) {
  validateRule(rule, devices)
  requireValue(Number.isFinite(scenario.idleMinutes) && scenario.idleMinutes >= 0 && scenario.idleMinutes <= 1440 && validDay(scenario.date), '预览条件无效')
  const day = calendarDay(calendar, scenario.date)
  return rule.deviceIds.map(id => {
    const d = devices.find(v => v.id === id)
    const reason = !d.online ? '设备离线，跳过' : rule.respectCalendar && !day.teaching ? '校历为休息日，跳过' : rule.requireNoLesson && scenario.inLesson ? '正在授课，中止动作' : scenario.idleMinutes < rule.idleMinutes ? '未达到空闲阈值' : scenario.cancelled ? '教师取消，流程中止' : ''
    return { deviceId: id, name: d.name, state: reason ? 'SKIPPED' : 'PREVIEW', reason: reason || `提醒 → 等待 ${rule.delayMinutes} 分钟 → ${rule.action === 'lock' ? '锁屏' : '关机'}（模拟）` }
  })
}
const intervals = (start,end) => { const a=timeMinutes(start),b=timeMinutes(end); requireValue(Number.isFinite(a)&&Number.isFinite(b)&&a!==b,'时段无效'); return a<b?[[a,b]]:[[a,1440],[0,b]] }
export function conflicts(policies) {
  const found = []
  for (let i=0;i<policies.length;i++) for (let j=i+1;j<policies.length;j++) {
    const a=policies[i],b=policies[j],x=a.revisions.at(-1).config,y=b.revisions.at(-1).config
    const shared=x.deviceIds.filter(id=>y.deviceIds.includes(id))
    if (shared.length && x.action!==y.action && intervals(x.start,x.end).some(p=>intervals(y.start,y.end).some(q=>Math.max(p[0],q[0])<Math.min(p[1],q[1])))) found.push({id:`${a.id}:${b.id}`,left:a.name,right:b.name,deviceIds:shared,reason:'相同设备的时段重叠且动作不同，请人工确认优先级。'})
  }
  return found
}
export function configDiff(a,b) { return [...new Set([...Object.keys(a),...Object.keys(b)])].filter(k=>JSON.stringify(a[k])!==JSON.stringify(b[k])).map(key=>({key,before:a[key],after:b[key]})) }
export function restoreVersion(policy, version, note) {
  const old=policy.revisions.find(r=>r.version===version); requireValue(old,'历史版本不存在'); requireValue(note?.trim(),'请填写恢复原因')
  const row={version:policy.revisions.at(-1).version+1,at:Date.now(),config:clone(old.config),note:`恢复自 v${version}：${note.trim()}`}; policy.revisions.push(row); return row
}
export function transitionTicket(ticket, next, actor, note, assignee='') {
  const transitions={NEW:['ASSIGNED'],ASSIGNED:['IN_PROGRESS'],IN_PROGRESS:['RESOLVED'],RESOLVED:['CLOSED','IN_PROGRESS'],CLOSED:[]}
  requireValue(transitions[ticket.state]?.includes(next),'工单状态已变化，请重新打开')
  requireValue(actor?.trim() && note?.trim(),'请填写处理说明')
  if(next==='ASSIGNED')requireValue(assignee?.trim(),'请填写接单人')
  if(assignee)ticket.assignee=assignee.trim()
  ticket.state=next;ticket.history.push({at:Date.now(),actor,text:note.trim(),state:next})
}
export function preflightResults(settings, devices, telemetry, calendar, date) {
  deviceSelection(settings.deviceIds, devices)
  requireValue([settings.audio,settings.disk,settings.network,settings.client].some(Boolean),'请至少选择一项检查')
  requireValue(Number.isFinite(settings.diskMin)&&settings.diskMin>=1&&settings.diskMin<=1024&&Number.isFinite(settings.latencyMax)&&settings.latencyMax>=1&&settings.latencyMax<=10000,'检查阈值无效')
  const day=calendarDay(calendar,date)
  return settings.deviceIds.map(id=>{
    const d=devices.find(v=>v.id===id),m=telemetry[id]||{},issues=[]
    if(!day.teaching)return {deviceId:id,name:d.name,state:'SKIPPED',issues:['校历休息日，跳过自检']}
    if(!d.online)return {deviceId:id,name:d.name,state:'OFFLINE',issues:['设备离线，尚未检查']}
    if(settings.audio && m.audio!==true)issues.push(m.audio===false?'未检测到音频输出':'音频数据缺失')
    if(settings.client && m.client!==true)issues.push('客户端状态缺失或异常')
    if(settings.disk && (!Number.isFinite(m.diskGB)||m.diskGB<settings.diskMin))issues.push(Number.isFinite(m.diskGB)?`可用磁盘 ${m.diskGB} GB`:'磁盘数据缺失')
    if(settings.network && (!Number.isFinite(m.latencyMs)||m.latencyMs>settings.latencyMax))issues.push(Number.isFinite(m.latencyMs)?`网络延迟 ${m.latencyMs} ms`:'网络数据缺失')
    return {deviceId:id,name:d.name,state:issues.length?'ATTENTION':'PASS',issues:issues.length?issues:['所选检查项正常（示例采样）']}
  })
}
export function validateIdentity(value) {
  const v=clone(value);requireValue(v.name?.trim(),'请填写身份源名称');requireValue(v.emergencyLogin===true,'须保留本地管理员应急登录');requireValue(['AUDITOR','OPERATOR'].includes(v.role),'默认角色只可为只读审计或运维')
  const url=(raw,protocols)=>{let u;try{u=new URL(raw)}catch{throw new Error('服务地址格式无效')};requireValue(protocols.includes(u.protocol)&&!u.username&&!u.password&&!u.hash&&!u.search,'服务地址协议、凭据或参数不符合要求');return u}
  if(v.protocol==='OIDC'){url(v.issuer,['https:']);requireValue(v.clientId?.trim(),'请填写 Client ID');const cb=url(v.redirectUri,['https:','http:']);requireValue(cb.protocol==='https:'||['localhost','127.0.0.1','[::1]'].includes(cb.hostname),'非本机回调须使用 HTTPS')}
  else {requireValue(v.protocol==='LDAP','身份协议无效');url(v.server,['ldaps:']);requireValue(v.baseDn?.trim()&&/^[a-zA-Z][\w-]*$/.test(v.userField)&&/^[a-zA-Z][\w-]*$/.test(v.groupField),'请检查目录根和属性字段')}
  return v
}
export function approvalFingerprint(row) { return JSON.stringify({action:row.action,deviceIds:[...row.deviceIds].sort(),reason:row.reason}) }
export function createApproval(form, devices, actor, hours) {
  deviceSelection(form.deviceIds,devices);requireValue(['SHUTDOWN','UNINSTALL','POLICY'].includes(form.action),'审批动作无效');requireValue(form.reason?.trim(),'请填写申请原因');requireValue(Number.isInteger(hours)&&hours>=1&&hours<=168,'有效期须为1—168小时')
  const row={...clone(form),id:uid(),requestedBy:actor,requestedAt:Date.now(),expiresAt:Date.now()+hours*3600000,state:'PENDING',history:[]};row.fingerprint=approvalFingerprint(row);return row
}
export function decideApproval(row, decision, actor, note, now=Date.now()) {
  requireValue(row.state==='PENDING','申请已经处理');requireValue(now<row.expiresAt,'审批已过期，请重新申请');requireValue(actor!==row.requestedBy,'不能审批自己的申请');requireValue(['APPROVED','REJECTED'].includes(decision)&&note?.trim(),'请选择结果并填写审批说明');requireValue(approvalFingerprint(row)===row.fingerprint,'申请内容已改变，请重新申请')
  row.state=decision;row.history.push({at:now,actor,note:note.trim(),decision})
}
export function simulateApproved(row, devices, now=Date.now()) {
  requireValue(row.state==='APPROVED'&&now<row.expiresAt,'仅可预览有效且已批准的申请');requireValue(approvalFingerprint(row)===row.fingerprint,'申请内容已变化，审批失效')
  deviceSelection(row.deviceIds,devices);return row.deviceIds.map(id=>{const d=devices.find(v=>v.id===id);return {deviceId:id,name:d.name,result:d.online?'模拟可投递，未创建真实指令':'离线等待，未执行'}})
}
export function searchEntries(entries, query) {
  const tokens=query.trim().toLowerCase().split(/\s+/).filter(Boolean)
  return entries.filter(e=>tokens.every(t=>`${e.title} ${e.description||''} ${e.keywords||''}`.toLowerCase().includes(t))).slice(0,60)
}
export function repairUrl(base, deviceId, demo) {
  const source=new URL(base), url=new URL(source.pathname,source.origin);if(demo)url.searchParams.set('demo','1');url.searchParams.set('repairDevice',deviceId);url.hash='work-orders';return url.href
}
export function releaseSmartWorkspace(state) { state.tickets.forEach(t=>t.photos.forEach(p=>p.url&&URL.revokeObjectURL(p.url))) }
