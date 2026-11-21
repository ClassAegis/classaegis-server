import test from 'node:test'
import assert from 'node:assert/strict'
import { demoRooms } from '../src/utils/patrol.js'
import {
  createInformationWorkspace, clone, validateAsset, assetInUse, validateSchedule, validateTargets,
  validateProgram, validateDisplayPolicy, saveInformationEntity, simulatePublish, programSeconds,
  checkBroadcast, startBroadcast, endBroadcast, filterUsage, usageSummary, aggregateUsage, dailyUsage,
  deviceUsage, csvText, campusDate, shiftDate, previousWeek, recentRange, makeReport, generateReport,
  reportText, deviceHealth, evaluateHealth, transitionIssue, validateHealthRules, validateReportSettings,
  evaluateTraffic, trafficSnapshot, refreshTraffic, validateTrafficSettings, formatBytes, mbpsToBytes,
  schedulesOverlap, validateBandwidthRule, simulateBandwidth, bandwidthDeleteReason,
} from '../src/utils/information-workspace.js'
const now=Date.parse('2026-11-14T12:00:00+08:00')
const make=()=>createInformationWorkspace(true,demoRooms,now)
const schedule=()=>({ name:'测试设置',enabled:true,startDate:'2026-11-14',endDate:'2026-12-14',days:[1,2,3,4,5,6,7],start:'08:00',end:'18:00',deviceIds:demoRooms.slice(0,6).map(r=>r.id) })
const rule=()=>({ ...schedule(),id:'',upMbps:5,downMbps:20 })

test('信息模块会话隔离，真实环境不混入演示业务记录，周一初始化也可生成上周快照',()=>{
  const a=make();a.programs[0].deviceIds.pop();assert.equal(make().programs[0].deviceIds.length,4)
  const real=createInformationWorkspace(false,demoRooms,now)
  for(const key of ['assets','programs','displayPolicies','liveSessions','usage','reports','healthIssues','bandwidthRules','bandwidthEvents'])assert.deepEqual(real[key],[])
  assert.equal(createInformationWorkspace(true,[],now).reports.length,0)
  const monday=createInformationWorkspace(true,demoRooms,Date.parse('2026-11-16T08:00:00+08:00'))
  assert.deepEqual(monday.reports[0].dates,['2026-11-09','2026-11-15'])
})
test('素材检查拒绝脚本协议与 URL 凭据，引用跨节目、壁纸、发布和直播追溯',()=>{
  assert.ok(validateAsset({name:'测试',kind:'url',url:'javascript:alert(1)'}))
  assert.ok(validateAsset({name:'测试',kind:'url',url:'https://admin:password@example.com'}))
  assert.equal(validateAsset({name:'测试',kind:'url',url:'https://example.com/path?a=1'}),'')
  const s=make();assert.equal(assetInUse(s,'asset-welcome'),true);assert.equal(assetInUse(s,'missing'),false)
  s.liveSessions.push({assetId:'asset-web'});assert.equal(assetInUse(s,'asset-web'),true)
})
test('设备和日期范围严格校验，单日内没有执行星期时拒绝保存',()=>{
  assert.ok(validateTargets(['preview-0','preview-0'],demoRooms));assert.ok(validateTargets(['missing'],demoRooms))
  assert.equal(validateSchedule(schedule(),demoRooms),'')
  assert.ok(validateSchedule({...schedule(),endDate:'2026-02-30'},demoRooms))
  assert.ok(validateSchedule({...schedule(),start:'18:00',end:'08:00'},demoRooms))
  assert.match(validateSchedule({...schedule(),endDate:'2026-11-14',days:[1]},demoRooms),/没有/)
})
test('节目单检查真实素材引用、时长和循环，模拟发布保存独立快照与离线跳过',()=>{
  const s=make(),p=clone(s.programs[0]);assert.equal(validateProgram(p,s,demoRooms),'');assert.equal(programSeconds(p),64)
  assert.ok(validateProgram({...p,items:[{assetId:'unknown',seconds:5}]},s,demoRooms))
  assert.ok(validateProgram({...p,items:[{assetId:'asset-welcome',seconds:NaN}]},s,demoRooms))
  const run=simulatePublish(s,'program',p,demoRooms,now);p.items[0].seconds=100
  assert.equal(run.snapshot.items[0].seconds,15);assert.equal(run.targets.filter(t=>t.state==='离线跳过').length,1)
  assert.throws(()=>simulatePublish(s,'program',{...p,enabled:false},demoRooms),/启用/)
  assert.equal(saveInformationEntity('programs',{...p,name:'更新节目'},s,demoRooms),'');assert.equal(s.programs.length,1)
})
test('显示策略限制为图片且不重复，轮播与空闲阈值不可为非法值',()=>{
  const s=make(),p=clone(s.displayPolicies[0]);assert.equal(validateDisplayPolicy(p,s,demoRooms),'')
  assert.ok(validateDisplayPolicy({...p,assetIds:['asset-chime']},s,demoRooms))
  assert.ok(validateDisplayPolicy({...p,assetIds:['asset-welcome','asset-welcome']},s,demoRooms))
  assert.ok(validateDisplayPolicy({...p,interval:4},s,demoRooms));assert.ok(validateDisplayPolicy({...p,idleMinutes:Infinity},s,demoRooms))
})
test('直播检查离线和媒体来源，设备互斥、结束幂等，允许结束后再加入',()=>{
  const s=make(),form={ name:'测试直播',source:'desktop',quality:'720p',volume:40,assetId:'',deviceIds:['preview-0','preview-3'] }
  assert.equal(checkBroadcast(form,s,demoRooms).every(c=>c.ok),true)
  assert.throws(()=>startBroadcast(s,{...form,deviceIds:['preview-3']},demoRooms),/可用性/)
  assert.throws(()=>startBroadcast(s,{...form,source:'media',assetId:'asset-welcome'},demoRooms),/来源/)
  const first=startBroadcast(s,form,demoRooms,now);assert.throws(()=>startBroadcast(s,form,demoRooms),/互斥/)
  endBroadcast(s,first.id,now+3000);endBroadcast(s,first.id,now+8000);assert.equal(first.endedAt,now+3000)
  assert.equal(first.targets[1].state,'离线跳过');assert.ok(startBroadcast(s,form,demoRooms,now+10000))
})
test('统计按校园日期、分组与设备交集筛选，汇总、排行、日趋势数值守恒',()=>{
  const s=make(),rows=filterUsage(s,{dates:recentRange(7,now),groupId:'building-1'},demoRooms)
  assert.equal(rows.length,7*12);assert.equal(usageSummary(rows).devices,12)
  assert.equal(filterUsage(s,{dates:recentRange(7,now),groupId:'building-2',deviceId:'preview-0'},demoRooms).length,0)
  assert.deepEqual(filterUsage(s,{dates:null},demoRooms),[])
  const summary=usageSummary(rows);assert.ok(summary.activeMinutes<=summary.onMinutes)
  assert.equal(dailyUsage(rows).reduce((n,r)=>n+r.onMinutes,0),summary.onMinutes)
  assert.equal(deviceUsage(rows,demoRooms).reduce((n,r)=>n+r.activeMinutes,0),summary.activeMinutes)
  assert.ok(aggregateUsage(rows,'apps').reduce((n,r)=>n+r.minutes,0)<=summary.activeMinutes)
  assert.ok(aggregateUsage(rows,'sites').every(r=>r.devices===12))
})
test('跨午夜重进页面仍按会话采样时刻选择完整七天，避免默认范围漂移',()=>{
  const s=make(), snapshotRange=recentRange(7,s.generatedAt), nextDayRange=recentRange(7,now+86400000)
  assert.equal(filterUsage(s,{dates:snapshotRange},demoRooms).length,7*24)
  assert.equal(filterUsage(s,{dates:nextDayRange},demoRooms).length,6*24)
  assert.deepEqual(previousWeek(s.generatedAt),s.reports[0].dates)
})
test('CSV 真实转义中文、引号和换行，阻止公式注入；流量单位区分比特和字节',()=>{
  const csv=csvText(['名称','备注'],[['=HYPERLINK("x")','中,文\n换行']]);assert.ok(csv.startsWith('\ufeff'));assert.match(csv,/'=HYPERLINK/);assert.match(csv,/"中,文\n换行"/)
  assert.equal(mbpsToBytes(8,1),1000000);assert.equal(formatBytes(1024**3),'1.00 GiB');assert.equal(formatBytes(NaN),'—')
})
test('健康评估幂等，忽略保持到恢复，人工解决后仍异常会重新发现，离线不恢复资源问题',()=>{
  const s=make(),count=s.healthIssues.length;evaluateHealth(s,demoRooms,now+1000);assert.equal(s.healthIssues.length,count)
  const disk=s.healthIssues.find(i=>i.code==='DISK');assert.ok(disk)
  assert.ok(transitionIssue(s,disk.id,'CLAIMED',''))
  assert.equal(transitionIssue(s,disk.id,'CLAIMED','已安排检查',now),'');assert.ok(transitionIssue(s,disk.id,'CLAIMED','重复'))
  assert.equal(transitionIssue(s,disk.id,'IGNORED','设备维护中',now),'');evaluateHealth(s,demoRooms,now+1000)
  assert.equal(s.healthIssues.filter(i=>i.deviceId===disk.deviceId && i.code==='DISK').length,1)
  s.healthRules.diskMiB=512;evaluateHealth(s,demoRooms,now+2000);assert.equal(disk.state,'RESOLVED')
  s.healthRules.diskMiB=2048;evaluateHealth(s,demoRooms,now+3000)
  const reopened=s.healthIssues.find(i=>i.deviceId===disk.deviceId && i.code==='DISK' && i.state==='OPEN');assert.ok(reopened)
  const offline=clone(demoRooms);offline.find(r=>r.id===disk.deviceId).online=false;evaluateHealth(s,offline,now+4000);assert.equal(reopened.state,'OPEN')
  assert.ok(validateHealthRules({diskMiB:Infinity,memoryMiB:512,offlineMinutes:3}))
})
test('心跳阈值影响示例评分，过期资源不参与评分或恢复',()=>{
  const low=deviceHealth(demoRooms,{diskMiB:2048,memoryMiB:512,offlineMinutes:3})
  const high=deviceHealth(demoRooms,{diskMiB:2048,memoryMiB:512,offlineMinutes:6})
  assert.ok(low[0].findings.includes('OFFLINE'));assert.equal(high[0].findings.length,0);assert.equal(low[0].metricsAvailable,false)
})
test('速率样例离线为零，阈值变更联动异常中心且不被健康扫描误关',()=>{
  const s=make(),offline=trafficSnapshot(s,demoRooms).find(r=>r.id==='preview-3');assert.equal(offline.downMbps,0)
  const before=s.usage.length;refreshTraffic(s,now+1000);assert.equal(s.trafficAt,now+1000);assert.equal(s.usage.length,before)
  s.trafficSettings={downMbps:1,upMbps:1};evaluateTraffic(s,demoRooms,now)
  const network=s.healthIssues.find(i=>i.code==='NETWORK' && i.state==='OPEN');assert.ok(network)
  evaluateHealth(s,demoRooms,now);assert.equal(network.state,'OPEN')
  s.trafficSettings={downMbps:1000,upMbps:1000};evaluateTraffic(s,demoRooms,now);assert.equal(network.state,'RESOLVED')
  assert.ok(validateTrafficSettings({downMbps:0,upMbps:10}))
})
test('周报按校园完整自然周处理跨年与周一边界，覆盖不足七日时拒绝',()=>{
  assert.equal(campusDate(Date.parse('2026-11-14T20:00:00Z')),'2026-11-15')
  assert.equal(shiftDate('2026-12-31',1),'2027-01-01')
  assert.deepEqual(previousWeek(Date.parse('2027-01-04T10:00:00+08:00')),['2026-12-28','2027-01-03'])
  const s=make();assert.throws(()=>makeReport(s,demoRooms,['2026-11-09','2026-11-14'],['usage'],now),/连续 7/)
  assert.throws(()=>makeReport(s,demoRooms,['2026-10-11','2026-10-17'],['usage'],now),/不足 7/)
  assert.throws(()=>makeReport(s,demoRooms,['2026-11-08','2026-11-14'],['usage'],now),/已结束/)
})
test('周报去重复用固定快照，内容筛选生效，生成时异常统计受首次发现日期约束',()=>{
  const s=make(),dates=recentRange(7,now),report=generateReport(s,demoRooms,dates,['usage','health'],now)
  assert.equal(generateReport(s,demoRooms,dates,['health','usage'],now+5000).id,report.id)
  const summary=report.summary.onMinutes;s.usage[0].onMinutes=99999;assert.equal(report.summary.onMinutes,summary)
  assert.equal(report.health.total,0);assert.match(reportText(report),/开机/);assert.doesNotMatch(reportText(report),/软件排行/)
  assert.ok(validateReportSettings({enabled:true,day:8,time:'08:00',sections:['usage']}))
  assert.ok(validateReportSettings({enabled:true,day:1,time:'08:00',sections:[]}))
})
test('限速冲突同时考虑设备、实际日期星期与时间，允许首尾相接和停用草稿',()=>{
  const s=make();s.bandwidthRules=[];const a=rule();assert.equal(saveInformationEntity('bandwidthRules',a,s,demoRooms),'')
  assert.match(validateBandwidthRule({...a,name:'冲突'},s,demoRooms),/重叠/)
  assert.equal(validateBandwidthRule({...a,enabled:false},s,demoRooms),'')
  assert.equal(validateBandwidthRule({...a,start:'18:00',end:'19:00'},s,demoRooms),'')
  assert.equal(schedulesOverlap({...a,startDate:'2026-11-14',endDate:'2026-11-15',days:[6]},{...a,startDate:'2026-11-15',endDate:'2026-11-16',days:[6]}),false)
  assert.equal(schedulesOverlap(a,{...a,deviceIds:['preview-10']}),false)
})
test('限速模拟区分离线与能力不支持，已应用不可改删，撤销离线可重试且历史目标快照不变',()=>{
  const s=make(),rooms=clone(demoRooms);s.bandwidthRules=[]
  assert.equal(saveInformationEntity('bandwidthRules',rule(),s,rooms),'');const r=s.bandwidthRules[0]
  const applied=simulateBandwidth(s,r,rooms,false,now),snapshot=clone(applied.targets)
  assert.equal(applied.targets.find(t=>t.deviceId==='preview-3').state,'离线跳过')
  assert.equal(applied.targets.find(t=>t.deviceId==='preview-5').state,'能力不支持（示例）')
  assert.ok(bandwidthDeleteReason(s,r));assert.throws(()=>simulateBandwidth(s,r,rooms),/先撤销/)
  rooms[0].online=false;const first=simulateBandwidth(s,r,rooms,true,now+1000)
  assert.equal(first.state,'PENDING_REVOKE');assert.ok(bandwidthDeleteReason(s,r));assert.deepEqual(applied.targets,snapshot)
  rooms[0].online=true;const second=simulateBandwidth(s,r,rooms,true,now+2000)
  assert.equal(second.state,'REVOKED');assert.equal(bandwidthDeleteReason(s,r),'');assert.equal(simulateBandwidth(s,r,rooms,true),null)
})
