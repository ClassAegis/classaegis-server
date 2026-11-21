import test from 'node:test'
import assert from 'node:assert/strict'
import { demoRooms, watermarkText } from '../src/utils/patrol.js'
import { createPatrolSettings, validateCamera } from '../src/utils/patrol-settings.js'
import { createTeachingWorkspace, copy, validateTeachingEntity, saveTeachingEntity, teachingDeleteReason, teachingCsv, parseTeachingCsv, commitTeachingImport, hasTeachingAccess, saveGrant, decideApplication, syncTeachingScopes, startRemoteSession, sessionEvent, endRemoteSession } from '../src/utils/teaching-workspace.js'
import { createTimetableState, validateTimetable, resolveLesson, roomProfile } from '../src/utils/timetable.js'
import { writeTimetableWorkbook, readTimetableWorkbook } from '../src/utils/teaching-workbook.js'
const make = () => createTeachingWorkspace(true,demoRooms)
const now = Date.parse('2026-11-14T12:00:00+08:00')
test('教学种子会话独立，非演示模式没有师生或授权样例', () => {
  const state = make(); state.teachers[0].roomIds.pop()
  assert.equal(make().teachers[0].roomIds.length,2)
  const empty = createTeachingWorkspace(false,demoRooms)
  for (const key of ['teachers','students','courses','walkingGroups','grants','applications']) assert.equal(empty[key].length,0)
})
test('走班校验人数与容量，检查教师、学生、教室实际时段冲突，允许首尾相接', () => {
  const state = make(), base = { ...copy(state.walkingGroups[0]),id:'',code:'W002',name:'新分组' }
  assert.match(validateTeachingEntity('walkingGroups',base,state,demoRooms),/冲突/)
  const safe = { ...base,start:'16:40',end:'17:20' }
  assert.equal(saveTeachingEntity('walkingGroups',safe,state,demoRooms),'')
  assert.match(validateTeachingEntity('walkingGroups',{ ...base,code:'W003',day:4,capacity:2 },state,demoRooms),/容量/)
  assert.match(validateTeachingEntity('walkingGroups',{ ...base,code:'W004',day:4,studentIds:['missing'] },state,demoRooms),/学生/)
  assert.match(teachingDeleteReason('students',state.students[0],state),/移出/)
  assert.match(teachingDeleteReason('teachers',state.teachers[0],state),/关联/)
})
test('教学资料 CSV 支持中文往返与关联编号，整批失败无部分写入', () => {
  const state = make(), empty = make(); empty.students = []
  const result = parseTeachingCsv('students',teachingCsv('students',state,demoRooms),empty,demoRooms)
  assert.deepEqual(result.errors,[]); assert.equal(result.rows.length,18)
  const before = copy(empty.students)
  assert.ok(commitTeachingImport('students',[result.rows[0],result.rows[0]],empty,demoRooms)); assert.deepEqual(empty.students,before)
  assert.equal(commitTeachingImport('students',result.rows,empty,demoRooms),''); assert.equal(empty.students.length,18)
  const courseState=make(); courseState.courses=[]; courseState.walkingGroups=[]
  assert.deepEqual(parseTeachingCsv('courses',teachingCsv('courses',state,demoRooms),courseState,demoRooms).errors,[])
  assert.ok(parseTeachingCsv('students','坏标题\nX,Y',state,demoRooms).errors.length)
})
test('教师查看和控制分权，教室范围、过期时间精确生效', () => {
  const state = make()
  assert.equal(hasTeachingAccess(state,'teacher-0','preview-0','view',now),true)
  assert.equal(hasTeachingAccess(state,'teacher-0','preview-0','control',now),false)
  assert.equal(hasTeachingAccess(state,'teacher-0','preview-5','view',now),false)
  const expiry = Date.parse(state.grants[0].expiresAt)
  assert.equal(hasTeachingAccess(state,'teacher-0','preview-0','view',expiry),false)
  assert.match(saveGrant({ teacherId:'teacher-0',roomIds:['preview-0'],actions:['control'],expiresAt:new Date(now+1000).toISOString() },state,demoRooms,now),/查看/)
  assert.match(saveGrant({ teacherId:'teacher-0',roomIds:['preview-0'],actions:['view'],expiresAt:'bad' },state,demoRooms,now),/到期/)
})
test('申请重复审核不会重复授权，驳回须填写原因，任教同步不带来控制权限', () => {
  const state=make(), request=state.applications[0]
  assert.equal(decideApplication(state,request.id,true,'',demoRooms,now),'')
  const count=state.grants.length
  assert.ok(decideApplication(state,request.id,true,'',demoRooms,now)); assert.equal(state.grants.length,count)
  state.applications.push({ ...copy(request),id:'reject',status:'pending' })
  assert.match(decideApplication(state,'reject',false,'',demoRooms,now),/原因/)
  assert.equal(decideApplication(state,'reject',false,'不属于教研范围',demoRooms,now),'')
  syncTeachingScopes(state,now); const first=state.grants.length; syncTeachingScopes(state,now)
  assert.equal(state.grants.length,first)
  assert.ok(state.grants.filter(g=>g.source === '任教同步').every(g=>g.actions.join(',') === 'view'))
  assert.equal(hasTeachingAccess(state,'teacher-5','preview-5','control',now),false)
})
test('远控会话离线拒绝、互斥、到期关闭，结束幂等且拒绝迟到输入', () => {
  const state=make()
  assert.ok(startRemoteSession(state,{ ...demoRooms[0],online:false },'control',10,now).error)
  const {session}=startRemoteSession(state,demoRooms[0],'control',1,now)
  assert.ok(startRemoteSession(state,demoRooms[0],'talk',1,now).error)
  assert.equal(sessionEvent(session,'键盘','测试',now+1),'')
  assert.match(sessionEvent(session,'鼠标','late',now+60000),/到期/)
  const count=session.events.length
  assert.equal(endRemoteSession(session),false); assert.equal(session.events.length,count)
  assert.match(sessionEvent(session,'键盘','late',now+60001),/结束/)
})
test('多作息按教室匹配实际时间，跨课节标识仍能发现教师撞课', () => {
  const plan=copy(createTimetableState(true,demoRooms).plans[0]); plan.lessons=[]
  plan.profiles[1].periods=[{id:'winter-a',name:'冬季第一节',start:'08:45',end:'09:25'}]
  plan.roomProfiles={ 'preview-1':'winter' }
  plan.lessons=[{roomId:'preview-0',day:1,periodId:'period-1',subject:'语文',teacher:'同一老师'}, {roomId:'preview-1',day:1,periodId:'winter-a',subject:'数学',teacher:'同一老师'}]
  assert.match(validateTimetable(plan,demoRooms),/实际授课时间冲突/)
  plan.lessons[1].teacher='另一老师'; assert.equal(validateTimetable(plan,demoRooms),'')
  const context=resolveLesson({plans:[plan]},'2026-11-16','08:50')
  assert.equal(context.lessons.length,2); assert.equal(context.multiProfile,true)
  assert.equal(roomProfile(plan,'preview-1').name,'冬季备用作息')
  plan.roomProfiles['preview-1']='missing'; assert.match(validateTimetable(plan,demoRooms),/关联/)
})
test('Excel 真实工作簿往返保留中文课表，错误与公式不能导入', async () => {
  const plan=copy(createTimetableState(true,demoRooms).plans[0])
  const buffer=await writeTimetableWorkbook(plan,demoRooms)
  assert.equal(new Uint8Array(buffer)[0],0x50); assert.equal(new Uint8Array(buffer)[1],0x4b)
  const parsed=await readTimetableWorkbook(buffer,plan,demoRooms)
  assert.deepEqual(parsed.errors,[]); assert.equal(parsed.rows.length,180)
  const ExcelJS=(await import('exceljs')).default, book=new ExcelJS.Workbook(); await book.xlsx.load(buffer)
  book.getWorksheet('课表').getCell('D2').value={formula:'1+1',result:2}
  const invalid=await readTimetableWorkbook(await book.xlsx.writeBuffer(),plan,demoRooms)
  assert.match(invalid.errors[0],/公式/)
  const template=await readTimetableWorkbook(await writeTimetableWorkbook(plan,demoRooms,{template:true}),plan,demoRooms)
  assert.ok(template.errors.length)
})
test('统一水印包含校园时间快照，摄像头只允许安全凭据引用', () => {
  const settings=createPatrolSettings(true)
  const text=watermarkText({...settings.watermark,plan:true},'测试人','计划A',now)
  assert.match(text,/2026\/11\/14 12:00:00/);assert.match(text,/测试人/);assert.match(text,/计划A/)
  assert.match(validateCamera({...settings.cameras[0],credentialRef:'secret:password'},demoRooms,settings.cameras),/凭据引用/)
})
