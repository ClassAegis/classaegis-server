import { clone, campusDate, shiftDate, validateSchedule, validateTargets } from './information-workspace.js'
import { validTime } from './timetable.js'

export const terminalKinds = { applications:'软件与弹窗', websites:'网址过滤', cleanup:'清理与迁移', restore:'重启还原' }
export const riskKinds = { offTask:'非教学画面', violence:'疑似暴力内容', privacy:'疑似敏感信息' }
export const riskStates = { PENDING:'待复核', CONFIRMED:'已确认', DISMISSED:'误报', IGNORED:'已忽略' }
export const cleanKinds = { cache:'应用缓存', logs:'过期日志', downloads:'大文件' }
const uid = () => crypto.randomUUID()
const fail = message => { throw new Error(message) }
const int = (v,min,max) => Number.isInteger(v) && v>=min && v<=max
const nonempty = (v,max=80) => typeof v==='string' && !!v.trim() && v.trim().length<=max
const critical = new Set(['system','csrss.exe','winlogon.exe','svchost.exe','explorer.exe','dwm.exe','core.exe','ability.exe','launcher.exe','agent.exe','ocmctl.exe','core','ability','launcher','systemd','init'])
export function terminalPlatform(room, index=0) { return room.platform || (index%4===2?'linux':'windows') }
export function demoTerminalRooms(rooms) { return rooms.map((r,i)=>({...r,platform:terminalPlatform(r,i),capabilitySample:true})) }
export function terminalSchedule(rooms, now=Date.now()) {
  return { id:'', name:'', enabled:true, platform:'windows', deviceIds:rooms.slice(0,4).map(r=>r.id), startDate:campusDate(now),endDate:shiftDate(campusDate(now),30),days:[1,2,3,4,5],start:'08:00',end:'18:00' }
}
export function createTerminalWorkspace(demo=false, rooms=[], now=Date.now()) {
  const targets=demoTerminalRooms(rooms), schedule=terminalSchedule(targets,now)
  const state={generatedAt:now,applications:[],websites:[],cleanup:[],restore:[],policyRuns:[],matchEvents:[],scans:[],cleanTasks:[],virtualFiles:[],migrationFree:{},restoreChecks:[],riskPolicy:{enabled:false,categories:Object.keys(riskKinds),threshold:80,intervalSeconds:30,retentionDays:7,deviceIds:[],localOnly:true,saveEvidence:true},riskCases:[],riskAudit:[],storagePolicy:{enabled:false,intervalHours:24,retentionDays:30,mediaDays:14,logDays:30,warningPercent:85,scopes:['database','policies']},volumes:[],edgeNodes:[],backups:[],restoreExercises:[]}
  if(!demo)return state
  state.applications=[{...clone(schedule),id:'app-teaching',name:'上课软件与弹窗策略',mode:'deny',softwareEnabled:true,popupEnabled:true,software:[{process:'game.exe',note:'非教学应用'}],teaching:['seewo.exe','wps.exe','chrome.exe'],windows:[{process:'adhelper.exe',title:'*推广*',className:'',action:'close',note:'推广窗口'}]}]
  state.websites=[{...clone(schedule),platform:'all',id:'web-teaching',name:'教学网络访问策略',mode:'deny',domains:[{domain:'games.example',subdomains:true,note:'非教学网站'}],teachingDomains:[{domain:'basic.smartedu.cn',subdomains:true,note:'教学平台'}]}]
  state.cleanup=[{...clone(schedule),id:'clean-cache',name:'缓存与过期日志清理',action:'clean',roots:['C:/ClassAegisDemo/cache','C:/ClassAegisDemo/logs'],categories:['cache','logs'],olderDays:7,minMiB:1,destination:'D:/ClassAegisDemo/archive'}]
  state.restore=[{...clone(schedule),id:'restore-draft',name:'教室重启还原草稿',provider:'none',protectedVolumes:['C:'],excludedPaths:['D:/Teaching'],recovery:'reboot',maintenanceStart:'18:00',maintenanceEnd:'20:00',upgradePassThrough:false}]
  for(const [i,room] of targets.entries()) {
    const base=room.platform==='windows'?'C:/ClassAegisDemo':'/var/lib/classaegis-demo'
    const entries=[['cache/app-cache.bin','cache',64*1024**2,14,false],['cache/recent.tmp','cache',2*1024**2,1,false],['logs/old.log','logs',8*1024**2,45,false],['logs/audit-current.log','logs',3*1024**2,60,true],['downloads/lesson.mp4','downloads',360*1024**2,30,false],['downloads/archive.zip','downloads',3*1024**3,60,false],['downloads/教学资料.docx','downloads',2*1024**2,30,true]]
    state.virtualFiles.push(...entries.map(([path,category,size,ageDays,protectedFile],j)=>({id:`vf-${i}-${j}`,deviceId:room.id,path:`${base}/${path}`,category,size,ageDays,protected:protectedFile,exists:true,revision:1})))
    state.migrationFree[room.id]=2*1024**3
  }
  state.riskPolicy.deviceIds=targets.slice(0,4).map(r=>r.id)
  state.riskCases=targets.slice(0,5).map((r,i)=>({id:`risk-example-${i}`,deviceId:r.id,deviceName:r.name,category:Object.keys(riskKinds)[i%3],confidence:[93,87,76,91,68][i],state:i===4?'DISMISSED':'PENDING',at:now-(i+1)*3600000,evidence:'generated',sample:true,model:'预置情景 · 未运行模型',events:i===4?[{id:'risk-review-seed',at:now-60000,actor:'演示管理员',state:'DISMISSED',note:'教学素材场景，示例人工复核'}]:[]}))
  state.volumes=[{id:'sp-data',name:'校内 SP 数据盘',path:'/srv/classaegis/data',total:512*1024**3,used:218*1024**3,categories:[{name:'媒体与资料',bytes:146*1024**3},{name:'数据库',bytes:28*1024**3},{name:'备份归档',bytes:32*1024**3},{name:'日志与其他',bytes:12*1024**3}]},{id:'edge-media',name:'边缘录像存储',path:'/srv/classaegis/media',total:1024*1024**3,used:864*1024**3,categories:[{name:'巡视录像',bytes:814*1024**3},{name:'截图与其他',bytes:50*1024**3}]}]
  state.edgeNodes=[{id:'edge-1',name:'一号教学楼边缘节点',online:true,lastSeenAt:now-30000,usedPercent:68},{id:'edge-2',name:'二号教学楼边缘节点',online:false,lastSeenAt:now-7200000,usedPercent:84}]
  return state
}

export function globMatch(pattern, value, caseSensitive=false) {
  if(typeof pattern!=='string' || pattern.length>128 || typeof value!=='string' || value.length>1000)return false
  // Greedy wildcard matching keeps user patterns out of the regular-expression engine.
  let p=0,v=0,star=-1,retry=0
  if(!caseSensitive){pattern=pattern.toLowerCase();value=value.toLowerCase()}
  while(v<value.length){if(pattern[p]==='?' || pattern[p]===value[v]){p++;v++}else if(pattern[p]==='*'){star=p++;retry=v}else if(star>=0){p=star+1;v=++retry}else return false}
  while(pattern[p]==='*')p++
  return p===pattern.length
}
const processValid = v => typeof v==='string' && /^[\p{L}\p{N}_. *?\-]{1,80}$/u.test(v) && v.trim()!=='' && !['*','?'].includes(v.trim())
function listError(values) { return !Array.isArray(values) || values.length>100 || values.some(v=>!processValid(v)) || new Set(values.map(v=>v.trim().toLowerCase())).size!==values.length }
export function validateApplications(value) {
  if(!['deny','allow'].includes(value.mode) || typeof value.softwareEnabled!=='boolean' || typeof value.popupEnabled!=='boolean')return '软件模式与启用状态无效'
  if(!Array.isArray(value.software) || listError(value.software.map(r=>r.process)))return '软件规则须为不重复的进程名，最多 100 条；不能仅使用通配符'
  if(value.softwareEnabled && value.mode==='allow' && !value.software.length)return '软件白名单模式至少需要一条允许规则'
  if(listError(value.teaching))return '教学白名单进程名无效或重复'
  if(!Array.isArray(value.windows) || value.windows.length>100 || value.windows.some(r=>(!r.process && !r.title && !r.className) || (r.process && !processValid(r.process)) || (r.title && (!nonempty(r.title,128) || /^[*?]+$/.test(r.title))) || (r.className && !nonempty(r.className,128)) || !['close','hide'].includes(r.action)))return '窗口规则须至少限定进程、标题或类名，并选择关闭或隐藏；禁止全窗口通配'
  return ''
}
export function testApplication(policy, input) {
  if(!nonempty(input.process,80) || /[\\/]/.test(input.process))fail('请填写进程名，不含目录')
  if(!['windows','linux'].includes(input.platform))fail('请选择测试平台')
  const process=input.process.trim(), sensitive=input.platform==='linux'
  const result=(action,reason)=>({action,reason,process,platform:input.platform})
  if(!policy.enabled)return result('ALLOW','策略已停用')
  if(policy.platform!=='all' && policy.platform!==input.platform)return result('SKIP','测试平台不在策略范围')
  if(critical.has(process.toLowerCase()))return result('ALLOW','系统关键进程或课佑自身进程，保护优先')
  if(policy.teaching.some(p=>globMatch(p,process,sensitive)))return result('ALLOW','命中教学白名单，优先放行')
  const matched=policy.software.some(r=>globMatch(r.process,process,sensitive))
  if(policy.softwareEnabled && (policy.mode==='deny'?matched:!matched))return result('BLOCK','命中软件限制策略')
  if(policy.popupEnabled && input.platform==='windows') {
    const rule=policy.windows.find(r=>(!r.process || globMatch(r.process,process)) && (!r.title || globMatch(r.title,input.title || '')) && (!r.className || globMatch(r.className,input.className || '')))
    if(rule)return result(rule.action==='hide'?'HIDE':'CLOSE',`命中窗口规则：${rule.note || rule.title || rule.process}`)
  }
  return result('ALLOW',policy.popupEnabled && input.platform==='linux'?'软件匹配放行；Linux 窗口拦截尚待适配':'未命中限制规则')
}
export function normalizeDomain(raw) {
  if(typeof raw!=='string')fail('域名无效')
  let domain=raw.trim().toLowerCase().replace(/\.$/,'')
  if(!domain || domain.length>253 || /[\s/@:#?*\\]/.test(domain))fail('请填写域名，不含协议、端口、路径或通配符；子域名单独勾选')
  try{domain=new URL(`https://${domain}`).hostname}catch{fail('域名格式无效')}
  if(domain.split('.').length<2 || domain.split('.').some(label=>!/^([a-z0-9]|[a-z0-9][a-z0-9-]{0,61}[a-z0-9])$/.test(label)) || /^\d+(\.\d+){3}$/.test(domain))fail('请填写有效域名，暂不支持 IP 地址规则')
  return domain
}
function normalizeDomainRows(rows) {
  if(!Array.isArray(rows) || rows.length>100)fail('域名规则最多 100 条')
  const result=rows.map(r=>({domain:normalizeDomain(r.domain),subdomains:r.subdomains,note:String(r.note || '').slice(0,120)}))
  if(result.some(r=>typeof r.subdomains!=='boolean') || new Set(result.map(r=>r.domain)).size!==result.length)fail('域名重复或子域名设置无效')
  return result
}
export function validateWebsites(value) {
  try {
    if(!['deny','allow'].includes(value.mode))return '网址模式无效'
    normalizeDomainRows(value.domains);normalizeDomainRows(value.teachingDomains)
    if(value.mode==='allow' && !value.domains.length && !value.teachingDomains.length)return '网址白名单模式至少填写一个允许域名'
    return ''
  }catch(e){return e.message}
}
export function testWebsite(policy, raw) {
  let url;try{url=new URL(raw)}catch{fail('请填写完整 HTTP / HTTPS 网址')}
  if(!['http:','https:'].includes(url.protocol) || url.username || url.password)fail('仅支持不含账号密码的 HTTP / HTTPS 网址')
  const host=url.hostname.toLowerCase().replace(/\.$/,'')
  const matches=rows=>rows.some(r=>{const domain=normalizeDomain(r.domain);return host===domain || (r.subdomains && host.endsWith(`.${domain}`))})
  if(!policy.enabled)return {action:'ALLOW',host,reason:'策略已停用'}
  if(matches(policy.teachingDomains))return {action:'ALLOW',host,reason:'命中教学域名，优先放行'}
  const hit=matches(policy.domains), blocked=policy.mode==='deny'?hit:!hit
  return {action:blocked?'BLOCK':'ALLOW',host,reason:blocked?'命中当前网址限制模式':'符合当前网址放行规则'}
}

export function normalizeLocalPath(value, platform, allowVolume=false) {
  if(typeof value!=='string' || /[\x00-\x1f*?<>|]/.test(value))fail('目录格式无效')
  if(/^[\\/]{2}/.test(value.trim()))fail('不支持网络共享目录')
  let p=value.trim().replaceAll('\\','/').replace(/\/+/g,'/').replace(/\/$/,'')
  if(p.split('/').some(x=>x==='.' || x==='..'))fail('目录不能包含 . 或 .. 路径段')
  if(platform==='windows') {
    if(allowVolume && /^[A-Za-z]:$/.test(p))return `${p[0].toUpperCase()}:/`
    if(!/^[A-Za-z]:\//.test(p) || p.slice(2).includes(':'))fail('Windows 目录须为本地盘符绝对路径')
    p=p[0].toUpperCase()+p.slice(1)
    if(!allowVolume && p.length<=3)fail('不允许选择磁盘根目录')
  }else if(platform==='linux') {if(allowVolume && value.trim()==='/')return '/';if(!p.startsWith('/') || p.startsWith('//') || (!allowVolume && p.length<2))fail('Linux 目录须为非根目录的绝对路径')}
  else fail('请选择 Windows 或 Linux 平台')
  return p
}
const pathKey=(p,platform)=>platform==='windows'?p.toLowerCase():p
export function pathWithin(path, root, platform) { const p=pathKey(path,platform),r=pathKey(root,platform);return p===r || p.startsWith(`${r}/`) }
export function validateCleanup(value) {
  try{
    if(!['clean','migrate'].includes(value.action) || !['windows','linux'].includes(value.platform))return '请选择清理／迁移和具体终端平台'
    if(!Array.isArray(value.roots) || !value.roots.length || value.roots.length>10)return '请设置 1—10 个目录规则'
    const roots=value.roots.map(p=>normalizeLocalPath(p,value.platform))
    if(new Set(roots.map(p=>pathKey(p,value.platform))).size!==roots.length)return '目录规则重复'
    const protectedRoots=value.platform==='windows'?['C:/Windows','C:/Program Files','C:/Program Files (x86)','C:/ProgramData/ClassAegis']:['/etc','/boot','/usr','/bin','/sbin','/proc','/sys','/dev','/var/lib/classaegis']
    if(roots.some(p=>protectedRoots.some(r=>pathWithin(p,r,value.platform) || pathWithin(r,p,value.platform))))return '系统与课佑业务目录不可作为清理／迁移根目录'
    if(!Array.isArray(value.categories) || !value.categories.length || new Set(value.categories).size!==value.categories.length || value.categories.some(k=>!cleanKinds[k]))return '请选择有效且不重复的文件类别'
    if(!int(value.olderDays,1,3650) || !int(value.minMiB,1,102400))return '文件年龄应为 1—3650 天，大小阈值为 1—102400 MiB'
    if(value.action==='migrate'){
      const destination=normalizeLocalPath(value.destination,value.platform)
      if(roots.some(r=>pathWithin(destination,r,value.platform) || pathWithin(r,destination,value.platform)))return '迁移目标不能与源目录相同或互相包含'
      if(protectedRoots.some(r=>pathWithin(destination,r,value.platform)))return '迁移目标不能是受保护系统目录'
    }
    return ''
  }catch(e){return e.message}
}
export function validateRestore(value) {
  if(!['windows','linux'].includes(value.platform))return '还原草稿须选择具体终端平台'
  if(!['none','uwf','third-party','overlay'].includes(value.provider))return '还原方案无效'
  if(value.provider==='uwf' && value.platform!=='windows' || value.provider==='overlay' && value.platform!=='linux')return '还原方案与平台不匹配'
  if(!Array.isArray(value.protectedVolumes) || !value.protectedVolumes.length || value.protectedVolumes.length>10 || new Set(value.protectedVolumes).size!==value.protectedVolumes.length || value.protectedVolumes.some(v=>value.platform==='windows'?!/^[A-Z]:$/.test(v):!['/','/home','/var'].includes(v)))return '请选择不重复且有效的受保护卷'
  if(!Array.isArray(value.excludedPaths) || value.excludedPaths.length>20)return '排除目录最多 20 项'
  try{value.excludedPaths.forEach(p=>normalizeLocalPath(p,value.platform))}catch(e){return e.message}
  if(!['reboot','manual'].includes(value.recovery) || typeof value.upgradePassThrough!=='boolean')return '恢复方式或升级设置无效'
  if(!validTime(value.maintenanceStart) || !validTime(value.maintenanceEnd) || value.maintenanceStart>=value.maintenanceEnd)return '维护窗口须为同一天内的有效时段'
  return ''
}
export function validateTerminalPolicy(kind,value,state,rooms) {
  if(!nonempty(value.name,60))return '策略名称须为 1—60 个字符'
  if(!['windows','linux','all'].includes(value.platform))return '策略平台无效'
  const base=validateSchedule(value,rooms);if(base)return base
  if(state[kind]?.some(p=>p.id!==value.id && p.name.trim()===value.name.trim()))return '策略名称已存在'
  const validator={applications:validateApplications,websites:validateWebsites,cleanup:validateCleanup,restore:validateRestore}[kind]
  return validator?validator(value):'不支持的策略类型'
}
export function saveTerminalPolicy(kind,value,state,rooms) {
  const error=validateTerminalPolicy(kind,value,state,rooms);if(error)return error
  if(value.id && !state[kind].some(r=>r.id===value.id))return '策略已不存在，请重新打开'
  if(!value.id && state[kind].length>=50)return '本次会话最多保存 50 份同类策略'
  const saved={...clone(value),id:value.id || uid(),name:value.name.trim()}
  if(kind==='websites'){saved.domains=normalizeDomainRows(saved.domains);saved.teachingDomains=normalizeDomainRows(saved.teachingDomains)}
  const index=state[kind].findIndex(p=>p.id===saved.id)
  if(index>=0)state[kind][index]=saved;else state[kind].unshift(saved)
  return ''
}
export function simulatePolicyRun(kind,policy,state,rooms,now=Date.now()) {
  const error=validateTerminalPolicy(kind,policy,state,rooms);if(error)fail(error)
  if(!['applications','websites'].includes(kind))fail('此策略不支持模拟下发')
  if(!policy.enabled)fail('请先启用策略')
  if(state.policyRuns.length>=100)fail('策略投递记录已达上限')
  const targets=policy.deviceIds.map(id=>{const room=rooms.find(r=>r.id===id);return {deviceId:id,name:room.name || room.sn,platform:room.platform,state:!room.online?'离线跳过':policy.platform!=='all' && policy.platform!==room.platform?'平台不符跳过':kind==='applications' && policy.popupEnabled && room.platform==='linux'?'软件模拟接收 · 窗口能力待适配':'模拟已接收'}})
  const run={id:uid(),kind,name:policy.name,policyId:policy.id,snapshot:clone(policy),at:now,targets};state.policyRuns.unshift(run);return run
}
export function recordMatch(state,kind,policy,input,now=Date.now()) {
  if(state.matchEvents.length>=200)fail('匹配测试记录已达上限')
  const result=kind==='applications'?testApplication(policy,input):testWebsite(policy,input.url)
  const event={id:uid(),kind,policyId:policy.id,policyName:policy.name,at:now,...result};state.matchEvents.unshift(event);return event
}

export function previewCleanup(state,policy,rooms,now=Date.now()) {
  const error=validateTerminalPolicy('cleanup',policy,state,rooms);if(error)fail(error)
  if(!policy.enabled)fail('请先启用策略')
  if(state.scans.length>=50)fail('本次会话扫描记录已达上限')
  const roots=policy.roots.map(p=>normalizeLocalPath(p,policy.platform))
  const targets=policy.deviceIds.map(id=>{const r=rooms.find(r=>r.id===id);return {deviceId:id,name:r.name || r.sn,state:!r.online?'离线跳过':r.platform!==policy.platform?'平台不符跳过':'已模拟扫描'}})
  const eligible=new Set(targets.filter(t=>t.state==='已模拟扫描').map(t=>t.deviceId))
  const items=state.virtualFiles.filter(f=>f.exists && eligible.has(f.deviceId) && roots.some(root=>pathWithin(f.path,root,policy.platform)) && policy.categories.includes(f.category) && f.ageDays>=policy.olderDays && f.size>=policy.minMiB*1024**2).map(f=>({...clone(f),eligible:!f.protected,reason:f.protected?'保护条目：审计日志或教学资料不处理':''}))
  const scan={id:uid(),policyId:policy.id,name:policy.name,at:now,snapshot:clone(policy),fingerprint:JSON.stringify(policy),targets,items,executed:false};state.scans.unshift(scan);return scan
}
export function executeCleanup(state,scanId,selectedIds,now=Date.now()) {
  const scan=state.scans.find(s=>s.id===scanId);if(!scan || scan.executed)fail('预览不存在或已执行，请重新扫描')
  const policy=state.cleanup.find(p=>p.id===scan.policyId)
  if(!policy || JSON.stringify(policy)!==scan.fingerprint)fail('策略已变更，请重新扫描')
  if(!Array.isArray(selectedIds) || !selectedIds.length || new Set(selectedIds).size!==selectedIds.length)fail('请选择不重复的待处理文件')
  if(now-scan.at>10*60000)fail('预览已超过 10 分钟，请重新扫描')
  if(state.cleanTasks.length>=100)fail('操作记录已达上限')
  const selected=selectedIds.map(id=>{const entry=scan.items.find(i=>i.id===id),current=state.virtualFiles.find(f=>f.id===id);if(!entry?.eligible || !current?.exists || current.revision!==entry.revision)fail('所选文件受保护或状态已变化，请重新预览');return current})
  const needed=new Map()
  if(policy.action==='migrate')for(const file of selected)needed.set(file.deviceId,(needed.get(file.deviceId)||0)+file.size)
  for(const [deviceId,bytes] of needed)if((state.migrationFree[deviceId] || 0)<bytes)fail('示例目标盘可用空间不足，未修改任何虚拟文件')
  const task={id:uid(),name:policy.name,at:now,action:policy.action,snapshot:clone(policy),bytes:selected.reduce((n,f)=>n+f.size,0),files:[]}
  for(const file of selected){
    const source=file.path
    if(policy.action==='clean')file.exists=false
    else{file.path=`${normalizeLocalPath(policy.destination,policy.platform)}/${uid()}-${source.split('/').at(-1)}`;state.migrationFree[file.deviceId]-=file.size}
    file.revision++;task.files.push({id:file.id,deviceId:file.deviceId,source,destination:policy.action==='migrate'?file.path:'',size:file.size,state:policy.action==='clean'?'虚拟条目已清理':'虚拟条目已迁移'})
  }
  scan.executed=true;state.cleanTasks.unshift(task);return task
}
export function preflightRestore(state,policy,rooms,now=Date.now()) {
  const error=validateTerminalPolicy('restore',policy,state,rooms);if(error)fail(error)
  if(state.restoreChecks.length>=100)fail('预检查记录已达上限')
  const record={id:uid(),name:policy.name,policyId:policy.id,at:now,snapshot:clone(policy),targets:policy.deviceIds.map(id=>{const r=rooms.find(r=>r.id===id);return {deviceId:id,name:r.name || r.sn,state:!r.online?'离线跳过':r.platform!==policy.platform?'平台不符跳过':'方案待接入 · 不可执行还原'}})}
  state.restoreChecks.unshift(record);return record
}

export function validateRiskPolicy(value,rooms) {
  const error=validateTargets(value.deviceIds,rooms);if(error)return error
  if(!Array.isArray(value.categories) || !value.categories.length || new Set(value.categories).size!==value.categories.length || value.categories.some(k=>!riskKinds[k]))return '请选择有效且不重复的风险分类'
  if(!int(value.threshold,50,99) || !int(value.intervalSeconds,5,300) || !int(value.retentionDays,1,30))return '置信阈值 50—99%，采样间隔 5—300 秒，留档 1—30 天'
  if(value.localOnly!==true || typeof value.enabled!=='boolean' || typeof value.saveEvidence!=='boolean')return '风险策略须仅校内处理，启用与留档开关必须有效'
  return ''
}
export function replayRiskSample(state,rooms,category,now=Date.now()) {
  const error=validateRiskPolicy(state.riskPolicy,rooms);if(error)fail(error)
  if(!state.riskPolicy.enabled)fail('请先启用演示策略草稿')
  if(!riskKinds[category] || !state.riskPolicy.categories.includes(category))fail('此情景未在策略分类中启用')
  const room=rooms.find(r=>state.riskPolicy.deviceIds.includes(r.id) && r.online);if(!room)fail('所选示例设备均离线，未生成提醒')
  if(state.riskCases.length>=100)fail('风险提醒记录已达上限')
  const item={id:uid(),deviceId:room.id,deviceName:room.name || room.sn,category,confidence:Math.max(92,state.riskPolicy.threshold),state:'PENDING',at:now,evidence:state.riskPolicy.saveEvidence?'generated':'none',sample:true,model:'手动回放预置情景 · 未运行模型',events:[]}
  state.riskCases.unshift(item);return item
}
export function reviewRisk(state,id,status,note,now=Date.now()) {
  const item=state.riskCases.find(c=>c.id===id)
  if(!item || item.state!=='PENDING' || !['CONFIRMED','DISMISSED','IGNORED'].includes(status))return '此记录已处理或状态无效'
  if(!nonempty(note,500))return '请填写 1—500 字复核说明'
  const event={id:uid(),at:now,actor:'演示管理员',state:status,note:note.trim()};item.state=status;item.events.push(event);state.riskAudit.unshift({...event,caseId:id});return ''
}
const escapeXml=value=>String(value).replace(/[<>&"']/g,c=>({'<':'&lt;','>':'&gt;','&':'&amp;','"':'&quot;',"'":'&apos;'}[c]))
export function riskEvidenceSvg(item) {
  return `<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="720"><rect width="1280" height="720" fill="#eef3f8"/><rect x="120" y="100" width="1040" height="460" rx="10" fill="#dfe8f1"/><text x="170" y="185" font-family="Microsoft YaHei,sans-serif" font-size="22" fill="#8298b0">CLASSAEGIS · 人工复核示意</text><text x="170" y="300" font-family="Microsoft YaHei,sans-serif" font-size="38" fill="#4c6885">${escapeXml(riskKinds[item.category])}</text><text x="170" y="365" font-family="Microsoft YaHei,sans-serif" font-size="22" fill="#8196ae">${escapeXml(item.deviceName)} · 不含真实学生或课堂画面</text><text x="50" y="635" font-family="Microsoft YaHei,sans-serif" font-size="18" fill="#8b9bae">前端生成示意图 · 非模型推理证据 · ${escapeXml(item.id)}</text><text x="50" y="675" font-family="Microsoft YaHei,sans-serif" font-size="16" fill="#8b9bae">${escapeXml(new Date(item.at).toISOString())}</text></svg>`
}

export function validateStoragePolicy(value) {
  if(typeof value.enabled!=='boolean' || !int(value.intervalHours,1,168) || !int(value.retentionDays,1,3650) || !int(value.mediaDays,1,365) || !int(value.logDays,7,3650) || !int(value.warningPercent,50,95))return '备份间隔 1—168 小时、归档 1—3650 天、媒体 1—365 天、日志 7—3650 天、告警 50—95%'
  if(!Array.isArray(value.scopes) || !value.scopes.length || new Set(value.scopes).size!==value.scopes.length || value.scopes.some(s=>!['database','policies','media'].includes(s)))return '请选择有效且不重复的备份范围'
  return ''
}
const canonical=value=>JSON.stringify(value && typeof value==='object'?Array.isArray(value)?value.map(v=>JSON.parse(canonical(v))):Object.fromEntries(Object.keys(value).sort().map(k=>[k,JSON.parse(canonical(value[k]))])):value)
export async function sha256(value) { const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(canonical(value)));return [...new Uint8Array(bytes)].map(n=>n.toString(16).padStart(2,'0')).join('') }
export async function createBackupManifest(state, now=Date.now()) {
  const error=validateStoragePolicy(state.storagePolicy);if(error)fail(error)
  if(state.backups.length>=50)fail('本次会话最多生成 50 份演示清单')
  const payload={format:'classaegis-demo-manifest',version:1,id:uid(),createdAt:now,sample:true,containsPayload:false,scopes:[...state.storagePolicy.scopes],counts:{applicationPolicies:state.applications.length,websitePolicies:state.websites.length,cleanupPolicies:state.cleanup.length,restoreDrafts:state.restore.length,riskCases:state.riskCases.length},note:'仅包含前端样例计数和范围，不含数据库、媒体、密钥或可恢复业务数据。'}
  const digest=await sha256(payload)
  const backup={id:payload.id,at:now,manifest:payload,sha256:digest,verifiedAt:null,verification:'NOT_CHECKED'};state.backups.unshift(backup);return backup
}
export async function verifyBackupManifest(value) {
  if(!value || typeof value!=='object' || !/^[a-f0-9]{64}$/.test(value.sha256 || ''))fail('清单摘要格式无效')
  const p=value.manifest
  const countKeys=['applicationPolicies','websitePolicies','cleanupPolicies','restoreDrafts','riskCases']
  if(p?.format!=='classaegis-demo-manifest' || p.version!==1 || p.sample!==true || p.containsPayload!==false || !nonempty(p.id,100) || !Number.isSafeInteger(p.createdAt) || !Array.isArray(p.scopes) || !p.scopes.length || new Set(p.scopes).size!==p.scopes.length || p.scopes.some(s=>!['database','policies','media'].includes(s)) || !p.counts || Array.isArray(p.counts) || Object.keys(p.counts).length!==countKeys.length || countKeys.some(k=>!int(p.counts[k],0,100000)))fail('清单格式或版本不匹配；不接受真实备份包')
  if(await sha256(p)!==value.sha256)fail('SHA-256 不匹配，清单已改变')
  return {ok:true,counts:clone(p.counts),note:'只验证演示清单完整性，不代表数据库备份或业务恢复成功。'}
}
export async function verifyStoredManifest(state,id,now=Date.now()) {
  const row=state.backups.find(b=>b.id===id);if(!row)fail('清单不存在')
  try{const result=await verifyBackupManifest(row);row.verifiedAt=now;row.verification='MANIFEST_OK';return result}catch(e){row.verification='FAILED';row.verifiedAt=null;throw e}
}
export function retentionPreview(state,now=Date.now()) {
  const newestVerified=[...state.backups].filter(b=>b.verification==='MANIFEST_OK').sort((a,b)=>b.at-a.at)[0]
  return state.backups.map(b=>({id:b.id,at:b.at,action:b.id===newestVerified?.id?'保留最后一份已校验清单':now-b.at>state.storagePolicy.retentionDays*86400000?'过期候选 · 仅预览':'保留期内'}))
}
export async function rehearseRestore(state,backupId,options,now=Date.now()) {
  const backup=state.backups.find(b=>b.id===backupId);if(!backup)fail('请选择清单')
  if(!['isolated-linux','isolated-windows'].includes(options.environment) || options.emptyTarget!==true || options.keysSeparate!==true)fail('请选择独立演练环境，并确认空目标库与密钥独立保管')
  await verifyBackupManifest(backup)
  if(state.restoreExercises.length>=50)fail('演练报告已达上限')
  const report={id:uid(),backupId,at:now,environment:options.environment,state:'CHECKLIST_ONLY',checks:['演示清单 SHA-256 匹配','清单格式版本兼容','演练前置条件已勾选','无业务载荷，未连接目标数据库'],note:'前端恢复演练清单，不执行恢复，不校验真实数据库可恢复性。'};state.restoreExercises.unshift(report);return report
}
