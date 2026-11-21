import test from 'node:test'
import assert from 'node:assert/strict'
import { demoRooms } from '../src/utils/patrol.js'
import { createPatrolSettings } from '../src/utils/patrol-settings.js'
import { createPatrolSession, appendPatrolRecord, validateSessionPlan, nextPatrolOccurrences, previewPatrolRun, simulatePatrolRun, filterPatrolRecords } from '../src/utils/patrol-session.js'

function fixture() {
  const session = createPatrolSession(true), settings = createPatrolSettings(true)
  const plan = session.plans[0]
  plan.enabled = true
  return { session, settings, plan }
}
const options = { demoMode: true, canWrite: true, requestId: 'run-1', now: Date.parse('2026-11-13T00:00:00Z') }

test('演示会话互不污染，真实模式不创建样例', () => {
  const first = createPatrolSession(true), second = createPatrolSession(true)
  first.plans[0].roomIds.push('extra'); first.records.pop()
  assert.equal(second.plans[0].roomIds.length, 2)
  assert.equal(second.records.length, 3)
  assert.deepEqual(createPatrolSession(), { plans: [], records: [], logs: [], runs: [] })
})
test('计划拒绝非法执行日、来源、重复名称及未知或重复教室', () => {
  const { plan } = fixture()
  assert.equal(validateSessionPlan(plan, demoRooms), '')
  for (const change of [{ days: [0] }, { days: [8] }, { days: [1, 1] }, { days: ['1'] }, { days: '1' }, { roomIds: 'x' }, { source: 'audio' }, { roomIds: ['missing'] }, { roomIds: ['preview-0', 'preview-0'] }, { name: 'x'.repeat(41) }, { name: 1 }]) {
    assert.ok(validateSessionPlan({ ...plan, ...change }, demoRooms), JSON.stringify(change))
  }
  assert.ok(validateSessionPlan({ ...plan, id: 'new' }, demoRooms, [plan]))
  assert.equal(validateSessionPlan(plan, demoRooms, [plan]), '')
  assert.ok(validateSessionPlan(null, demoRooms))
})
test('下次时段固定校园时区，排除当前瞬间并跨周末', () => {
  const { plan } = fixture()
  assert.deepEqual(nextPatrolOccurrences(plan, Date.parse('2026-11-13T00:29:00Z'), 2).map(at => new Date(at).toISOString()), ['2026-11-13T00:30:00.000Z', '2026-11-16T00:30:00.000Z'])
  assert.equal(new Date(nextPatrolOccurrences(plan, Date.parse('2026-11-13T00:30:00Z'))[0]).toISOString(), '2026-11-16T00:30:00.000Z')
  assert.deepEqual(nextPatrolOccurrences({ ...plan, days: [] }), [])
  assert.deepEqual(nextPatrolOccurrences(plan, NaN), [])
})
test('预检查分别识别边缘连接、存储、未关联、未检测与离线', () => {
  const { plan, settings } = fixture()
  assert.match(previewPatrolRun(plan, demoRooms, settings)[0].reason, /未通过/)
  settings.cameras[0].state = 'failed'
  assert.equal(previewPatrolRun(plan, demoRooms, settings)[0].ready, false)
  settings.cameras[0].state = 'success'
  assert.equal(previewPatrolRun(plan, demoRooms, settings)[0].ready, true)
  plan.roomIds = ['preview-2', 'preview-3']
  assert.match(previewPatrolRun(plan, demoRooms, settings)[0].reason, /未关联/)
  assert.match(previewPatrolRun(plan, demoRooms, settings)[1].reason, /离线/)
  plan.source = 'screen'
  assert.equal(previewPatrolRun(plan, demoRooms, settings)[0].ready, true)
  settings.edge.localStorage = false
  assert.match(previewPatrolRun(plan, demoRooms, settings)[0].reason, /存储/)
  settings.edge.connected = false
  assert.match(previewPatrolRun(plan, demoRooms, settings)[0].reason, /未模拟接入/)
})
test('部分完成保留跳过原因，重复请求不重复生成，快照与后续修改隔离', () => {
  const { session, plan, settings } = fixture()
  plan.source = 'screen'; plan.roomIds = ['preview-0', 'preview-3']; settings.watermark.plan = true
  const before = session.records.length
  const response = simulatePatrolRun(session, plan.id, demoRooms, settings, options)
  assert.equal(response.run.success, 1); assert.equal(response.run.skipped, 1)
  assert.equal(session.records.length, before + 1)
  assert.equal(session.records[0].duration, 2400)
  assert.ok(session.logs.some(row => row.type === '计划跳过' && row.roomId === 'preview-3'))
  assert.match(response.run.watermark, /课堂常态巡视/)
  assert.equal(simulatePatrolRun(session, plan.id, demoRooms, settings, options).duplicate, true)
  assert.equal(session.records.length, before + 1); assert.equal(session.runs.length, 1)
  assert.ok(simulatePatrolRun(session, 'another', demoRooms, settings, options).error)
  settings.recording.retention = 99; settings.edge.maxQuality = '540p'; plan.name = '修改后的计划'; plan.roomIds = []
  assert.equal(response.run.retention, 7); assert.equal(response.run.quality, '1080p'); assert.equal(response.run.planName, '课堂常态巡视')
  assert.equal(response.run.targets.length, 2)
  session.plans = []
  assert.equal(filterPatrolRecords(session.records, { planId: response.run.planId }).length, 1)
})
test('真实模式、只读、未启用及全部阻断均不创建执行记录', () => {
  const { session, plan, settings } = fixture()
  for (const change of [{ demoMode: false }, { canWrite: false }, { requestId: '' }]) assert.ok(simulatePatrolRun(session, plan.id, demoRooms, settings, { ...options, ...change }).error)
  assert.ok(simulatePatrolRun(session, plan.id, demoRooms, settings, options).error)
  plan.enabled = false
  assert.ok(simulatePatrolRun(session, plan.id, demoRooms, settings, options).error)
  assert.equal(session.runs.length, 0); assert.equal(session.logs.length, 0); assert.equal(session.records.length, 3)
})
test('记录支持计划、教室、类型、来源、文本和日期联合筛选', () => {
  const session = createPatrolSession()
  const at = new Date(2026, 10, 13, 12).getTime()
  appendPatrolRecord(session, { roomId: 'a', roomName: '一年级', planId: 'p', planName: '午间巡视', type: '巡视录制', content: '模拟' }, at)
  appendPatrolRecord(session, { roomId: 'a', roomName: '一年级', type: '巡视备注', content: '测试' }, at)
  assert.equal(filterPatrolRecords(session.records, { query: ' 午间 ', type: '巡视录制', roomId: 'a', planId: 'p', origin: 'plan', dates: [new Date(2026, 10, 13), new Date(2026, 10, 13)] }).length, 1)
  assert.equal(filterPatrolRecords(session.records, { origin: 'manual' }).length, 1)
  assert.equal(filterPatrolRecords(session.records, { roomId: 'unknown' }).length, 0)
  assert.equal(filterPatrolRecords(session.records, { dates: [new Date(2026, 10, 14), new Date(2026, 10, 14)] }).length, 0)
  assert.equal(session.logs.length, 2)
})
test('会话历史保留有界，记录与日志分别限制 200 条，执行 100 次', () => {
  const { session, plan, settings } = fixture(); plan.source = 'screen'; plan.roomIds = ['preview-0']
  for (let i = 0; i < 210; i++) simulatePatrolRun(session, plan.id, demoRooms, settings, { ...options, requestId: `r-${i}` })
  assert.equal(session.runs.length, 100); assert.equal(session.records.length, 200); assert.equal(session.logs.length, 200)
  assert.equal(session.runs[0].id, 'r-209'); assert.equal(session.runs.at(-1).id, 'r-110')
})
test('日期筛选按校园日界线，包含午夜并排除次日', () => {
  const rows = ['2026-11-12T15:59:59Z', '2026-11-12T16:00:00Z', '2026-11-13T15:59:59.999Z', '2026-11-13T16:00:00Z'].map((at, id) => ({ id, at: Date.parse(at) }))
  assert.deepEqual(filterPatrolRecords(rows, { dates: [new Date(2026, 10, 13), new Date(2026, 10, 13)] }).map(row => row.id), [1, 2])
})
