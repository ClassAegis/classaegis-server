import test from 'node:test'
import assert from 'node:assert/strict'
import { demoRooms } from '../src/utils/patrol.js'
import { clone } from '../src/utils/information-workspace.js'
import { createTerminalWorkspace, demoTerminalRooms, globMatch, validateApplications, testApplication, normalizeDomain, validateWebsites, testWebsite, recordMatch, normalizeLocalPath, validateCleanup, saveTerminalPolicy, simulatePolicyRun, previewCleanup, executeCleanup, validateRestore, preflightRestore, validateRiskPolicy, replayRiskSample, reviewRisk, riskEvidenceSvg, validateStoragePolicy, createBackupManifest, sha256, verifyBackupManifest, verifyStoredManifest, retentionPreview, rehearseRestore } from '../src/utils/terminal-workspace.js'
const now=Date.parse('2026-11-15T10:00:00+08:00'), rooms=demoTerminalRooms(demoRooms)
const make=()=>createTerminalWorkspace(true,demoRooms,now)
const app=(s=make())=>s.applications[0]

test('演示会话独立，真实模式没有虚拟文件、风险或存储业务记录',()=>{
  const a=make();a.applications[0].teaching.pop();assert.equal(make().applications[0].teaching.length,3)
  const real=createTerminalWorkspace(false,demoRooms,now)
  for(const key of ['applications','websites','cleanup','restore','virtualFiles','riskCases','volumes','edgeNodes','backups'])assert.deepEqual(real[key],[])
  assert.equal(rooms[2].platform,'linux');assert.equal(rooms[0].capabilitySample,true)
})
test('软件规则通配符安全匹配，窗口三条件 AND，白名单与系统保护优先',()=>{
  const p=app();assert.equal(globMatch('a*?.exe','ad.exe'),true);assert.equal(globMatch('(a+)+','aaaa'),false)
  assert.equal(testApplication(p,{process:'game.exe',platform:'windows'}).action,'BLOCK')
  p.mode='allow';assert.equal(testApplication(p,{process:'system',platform:'windows'}).action,'ALLOW');assert.equal(testApplication(p,{process:'seewo.exe',platform:'windows'}).action,'ALLOW')
  p.softwareEnabled=false;p.windows=[{process:'ad*.exe',title:'*推广*',className:'Window',action:'hide'}]
  assert.equal(testApplication(p,{process:'ad.exe',platform:'windows',title:'推广',className:'Window'}).action,'HIDE')
  assert.equal(testApplication(p,{process:'ad.exe',platform:'windows',title:'推广',className:'Other'}).action,'ALLOW')
})
test('Windows 进程匹配不分大小写，Linux 区分且窗口待适配',()=>{
  const p=app();p.platform='all'
  assert.equal(testApplication(p,{process:'GAME.EXE',platform:'windows'}).action,'BLOCK')
  assert.equal(testApplication(p,{process:'GAME.EXE',platform:'linux'}).action,'ALLOW')
  assert.match(testApplication(p,{process:'adhelper.exe',platform:'linux',title:'推广'}).reason,/待适配/)
  assert.throws(()=>testApplication(p,{process:'C:/game.exe',platform:'windows'}),/进程名/)
})
test('软件策略拒绝空白名单、重复规则和全窗口通配，保存失败不变更事实',()=>{
  const s=make(),p=clone(app(s));p.mode='allow';p.software=[];assert.ok(validateApplications(p))
  p.mode='deny';p.windows=[{title:'*',action:'close'}];assert.ok(validateApplications(p))
  p.windows=[];p.teaching=['a.exe','A.exe'];assert.ok(validateApplications(p))
  assert.ok(saveTerminalPolicy('applications',p,s,rooms));assert.equal(s.applications[0].mode,'deny')
  p.teaching=[];p.deviceIds=['not-found'];assert.ok(saveTerminalPolicy('applications',p,s,rooms))
})
test('域名规范化支持中文、尾点，拒绝路径、凭据、端口、IP 和通配符',()=>{
  assert.equal(normalizeDomain(' EXAMPLE.COM. '),'example.com');assert.match(normalizeDomain('教学.中国'),/^xn--/)
  for(const value of ['https://a.com','a.com/path','a.com:443','*.a.com','127.0.0.1','a@b.com','a..com'])assert.throws(()=>normalizeDomain(value))
})
test('网址黑白名单按域名边界与子域名选项匹配，教学放行优先',()=>{
  const p=make().websites[0]
  assert.equal(testWebsite(p,'https://child.games.example/a').action,'BLOCK')
  assert.equal(testWebsite(p,'https://notgames.example/a').action,'ALLOW')
  p.domains[0].subdomains=false;assert.equal(testWebsite(p,'https://child.games.example').action,'ALLOW')
  p.mode='allow';assert.equal(testWebsite(p,'https://unknown.example').action,'BLOCK')
  assert.equal(testWebsite(p,'https://basic.smartedu.cn').action,'ALLOW')
  assert.throws(()=>testWebsite(p,'https://user:pass@games.example'),/账号/);assert.throws(()=>testWebsite(p,'javascript:alert(1)'),/HTTP/)
  assert.ok(validateWebsites({...p,domains:[],teachingDomains:[]}))
})
test('网址测试历史脱敏，不保存查询参数、路径和凭据，域名保存消除重复',()=>{
  const s=make(),p=s.websites[0],e=recordMatch(s,'websites',p,{url:'https://games.example/private?token=secret'},now)
  assert.equal(e.host,'games.example');assert.equal(JSON.stringify(e).includes('secret'),false)
  const d=clone(p);d.domains=[{domain:'A.COM',subdomains:true},{domain:'a.com.',subdomains:false}]
  assert.ok(saveTerminalPolicy('websites',d,s,rooms));assert.equal(s.websites[0].domains.length,1)
})
test('投递按设备平台与在线跳过，历史保留策略快照，不随编辑变化',()=>{
  const s=make(),p=app(s),run=simulatePolicyRun('applications',p,s,rooms,now)
  assert.equal(run.targets[2].state,'平台不符跳过');assert.equal(run.targets[3].state,'离线跳过')
  p.name='新名称';assert.equal(run.name,'上课软件与弹窗策略')
  assert.throws(()=>simulatePolicyRun('applications',{...p,enabled:false},s,rooms),/启用/)
  p.deviceIds=['missing'];assert.throws(()=>simulatePolicyRun('applications',p,s,rooms),/设备/)
})
test('目录路径拒绝根、系统、网络共享、相对和遍历，迁移源目标不得包含',()=>{
  const p=make().cleanup[0]
  for(const path of ['C:/','C:/Windows/Temp','C:/ProgramData/ClassAegis/logs','C:/ClassAegisDemo/../Windows','relative','//server/share'])assert.ok(validateCleanup({...p,roots:[path]}),path)
  assert.ok(validateCleanup({...p,platform:'linux',roots:['/var/lib/classaegis/logs']}))
  assert.equal(normalizeLocalPath('c:\\Demo\\cache','windows'),'C:/Demo/cache')
  assert.equal(normalizeLocalPath('/var/tmp','linux'),'/var/tmp')
  assert.equal(normalizeLocalPath('c:/','windows',true),'C:/')
  assert.equal(normalizeLocalPath('/','linux',true),'/')
  assert.ok(validateCleanup({...p,action:'migrate',destination:'C:/ClassAegisDemo/cache/archive'}))
  assert.equal(validateCleanup(p),'')
})
test('清理预览保护日志可见但不可处理，选择注入、重复和二次执行被拒绝',()=>{
  const s=make(),scan=previewCleanup(s,s.cleanup[0],rooms,now),protectedFile=scan.items.find(f=>f.protected)
  assert.ok(protectedFile);assert.equal(protectedFile.eligible,false)
  assert.throws(()=>executeCleanup(s,scan.id,[protectedFile.id],now),/保护/)
  const ids=scan.items.filter(f=>f.eligible).map(f=>f.id)
  assert.throws(()=>executeCleanup(s,scan.id,[ids[0],ids[0]],now),/重复/)
  const task=executeCleanup(s,scan.id,ids,now);assert.equal(task.files.length,ids.length)
  assert.equal(s.virtualFiles.find(f=>f.id===protectedFile.id).exists,true)
  assert.throws(()=>executeCleanup(s,scan.id,ids,now),/已执行/)
})
test('策略变化、预览过期、文件版本变化均须重新扫描，无虚拟变更',()=>{
  for(const mode of ['policy','time','revision']){
    const s=make(),scan=previewCleanup(s,s.cleanup[0],rooms,now),id=scan.items.find(f=>f.eligible).id
    if(mode==='policy')s.cleanup[0].olderDays=8
    if(mode==='revision')s.virtualFiles.find(f=>f.id===id).revision++
    assert.throws(()=>executeCleanup(s,scan.id,[id],mode==='time'?now+600001:now),/重新/)
    assert.equal(s.virtualFiles.find(f=>f.id===id).exists,true);assert.equal(s.cleanTasks.length,0)
  }
})
test('迁移空间不足整批拒绝，足够时逐文件追踪新路径与空间扣减',()=>{
  const s=make(),p=s.cleanup[0];p.action='migrate';p.roots=['C:/ClassAegisDemo/downloads'];p.categories=['downloads']
  const scan=previewCleanup(s,p,rooms,now),ids=scan.items.filter(f=>f.eligible).map(f=>f.id),before=clone(s.virtualFiles)
  assert.throws(()=>executeCleanup(s,scan.id,ids,now),/空间不足/);assert.deepEqual(s.virtualFiles,before);assert.equal(scan.executed,false)
  const small=scan.items.filter(f=>f.eligible && f.size<1024**3),task=executeCleanup(s,scan.id,small.map(f=>f.id),now)
  assert.ok(task.files.every(f=>f.destination.startsWith('D:/ClassAegisDemo/archive/')))
  assert.equal(s.migrationFree[small[0].deviceId],2*1024**3-small[0].size)
})
test('还原方案校验平台、保护卷和维护窗口；在线预检始终待接入',()=>{
  const s=make(),p=s.restore[0];assert.equal(validateRestore(p),'')
  assert.ok(validateRestore({...p,provider:'overlay'}));assert.ok(validateRestore({...p,protectedVolumes:[]}));assert.ok(validateRestore({...p,maintenanceEnd:'16:00'}))
  const run=preflightRestore(s,p,rooms,now)
  assert.equal(run.targets[0].state,'方案待接入 · 不可执行还原');assert.equal(run.targets[3].state,'离线跳过')
  p.upgradePassThrough=true;assert.equal(run.snapshot.upgradePassThrough,false)
})
test('风险草稿限制校内、阈值和设备；离线与停用不回放情景',()=>{
  const s=make();assert.equal(validateRiskPolicy(s.riskPolicy,rooms),'')
  assert.ok(validateRiskPolicy({...s.riskPolicy,threshold:101},rooms));assert.ok(validateRiskPolicy({...s.riskPolicy,localOnly:false},rooms))
  assert.throws(()=>replayRiskSample(s,rooms,'offTask',now),/启用/)
  s.riskPolicy.enabled=true;s.riskPolicy.deviceIds=['preview-3'];assert.throws(()=>replayRiskSample(s,rooms,'offTask',now),/离线/)
  s.riskPolicy.deviceIds=['preview-0'];s.riskPolicy.saveEvidence=false
  const row=replayRiskSample(s,rooms,'offTask',now);assert.equal(row.evidence,'none');assert.equal(row.state,'PENDING');assert.match(row.model,/未运行/)
})
test('风险复核只允许待处理转终态，强制说明、审计留痕且不得覆盖',()=>{
  const s=make(),id=s.riskCases[0].id
  assert.ok(reviewRisk(s,id,'DISMISSED',' '));assert.ok(reviewRisk(s,id,'INVALID','说明'))
  assert.equal(reviewRisk(s,id,'DISMISSED','教学素材，人工确认误报',now),'')
  assert.equal(s.riskAudit[0].caseId,id);assert.equal(s.riskCases[0].events.length,1)
  assert.ok(reviewRisk(s,id,'CONFIRMED','更改'));assert.equal(s.riskCases[0].state,'DISMISSED')
  const svg=riskEvidenceSvg({...s.riskCases[0],deviceName:'<script>alert(1)</script>',id:'" onload="oops'})
  assert.equal(svg.includes('<script>'),false);assert.match(svg,/&lt;script&gt;/);assert.match(svg,/非模型推理证据/)
})
test('演示清单无业务载荷，实际 SHA-256 兼容键顺序并检测篡改与错误版本',async()=>{
  const s=make(),b=await createBackupManifest(s,now);assert.equal(b.manifest.containsPayload,false);assert.equal(b.sha256.length,64)
  assert.equal((await verifyBackupManifest(b)).ok,true)
  assert.equal(await sha256({b:2,a:{d:4,c:3}}),await sha256({a:{c:3,d:4},b:2}))
  const changed=clone(b);changed.manifest.counts.riskCases++;await assert.rejects(verifyBackupManifest(changed),/不匹配/)
  changed.manifest.version=2;await assert.rejects(verifyBackupManifest(changed),/版本/)
  changed.manifest.version=1;changed.manifest.counts={};changed.sha256=await sha256(changed.manifest);await assert.rejects(verifyBackupManifest(changed),/格式/)
  changed.manifest.counts=b.manifest.counts;changed.manifest.containsPayload=true;await assert.rejects(verifyBackupManifest(changed),/不接受真实/)
})
test('清单校验记录成功及失败，不通过摘要不得标记成功',async()=>{
  const s=make(),b=await createBackupManifest(s,now);await verifyStoredManifest(s,b.id,now);assert.equal(b.verification,'MANIFEST_OK');assert.equal(b.verifiedAt,now)
  b.manifest.counts.riskCases++;await assert.rejects(verifyStoredManifest(s,b.id,now));assert.equal(b.verification,'FAILED');assert.equal(b.verifiedAt,null)
})
test('保留期保护最后已校验清单，仅预览不删除',async()=>{
  const s=make(),old=now-60*86400000,a=await createBackupManifest(s,old),b=await createBackupManifest(s,old+1000)
  await verifyStoredManifest(s,a.id,now)
  const rows=retentionPreview(s,now);assert.equal(rows.find(r=>r.id===a.id).action,'保留最后一份已校验清单');assert.match(rows.find(r=>r.id===b.id).action,/过期候选/);assert.equal(s.backups.length,2)
})
test('恢复演练需空库与独立密钥，检查结果只为清单前置验证',async()=>{
  const s=make(),b=await createBackupManifest(s,now),options={environment:'isolated-linux',emptyTarget:true,keysSeparate:true}
  await assert.rejects(rehearseRestore(s,b.id,{...options,emptyTarget:false},now),/空目标库/)
  const result=await rehearseRestore(s,b.id,options,now);assert.equal(result.state,'CHECKLIST_ONLY');assert.match(result.note,/不执行恢复/)
  assert.equal(s.restoreExercises.length,1);b.manifest.counts.riskCases++;await assert.rejects(rehearseRestore(s,b.id,options,now),/不匹配/)
  assert.ok(validateStoragePolicy({...s.storagePolicy,warningPercent:99}));assert.ok(validateStoragePolicy({...s.storagePolicy,scopes:[]}))
})
