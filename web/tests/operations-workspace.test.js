import test from 'node:test'
import assert from 'node:assert/strict'
import { createOperationsWorkspace, createOperationsDemoRequest, nextScheduleRuns, validateDraft, validateDelivery, createDemoTask, simulateTask, retryDemoTask, countdownDays, copy } from '../src/utils/operations-workspace.js'

test('演示状态实例隔离，真实入口不生成示例资产或升级包', () => {
  const a = createOperationsWorkspace(true), b = createOperationsWorkspace(true), real = createOperationsWorkspace(false)
  a.assets[0].name = '已修改'; assert.notEqual(a.assets[0].name, b.assets[0].name)
  for (const key of Object.keys(real)) assert.deepEqual(real[key], [])
  assert.ok(a.upgrades[0].example)
})
test('场地层级和占用约束阻止误删；修改要求正确版本', async () => {
  const state = createOperationsWorkspace(true), request = createOperationsDemoRequest(state)
  await assert.rejects(request('/places/b1?revision=0', 'DELETE'), /下级/)
  await assert.rejects(request('/places', 'POST', { name: '坏层级', kind: 'ROOM', parentId: 'b1' }), /上级/)
  await request('/places/r0', 'PUT', { ...state.places.find(p => p.id === 'r0'), name: '新教室' })
  await assert.rejects(request('/places/r0', 'PUT', { name: '覆盖', kind: 'ROOM', parentId: 'f1', revision: 0 }), /版本/)
  assert.equal(state.places.find(p => p.id === 'r0').name, '新教室')
})
test('资产整批导入失败不会部分写入，楼栋筛选包含下级教室', async () => {
  const state = createOperationsWorkspace(true), request = createOperationsDemoRequest(state), before = copy(state.assets)
  await assert.rejects(request('/assets/import', 'POST', { rows: [{ sn: before[0].sn, assetCode: '新编号', revision: 0 }, { sn: '不存在', revision: 0 }] }), /不存在/)
  assert.deepEqual(state.assets, before)
  assert.equal((await request('/assets?placeId=b1')).total, 4)
  await assert.rejects(request('/assets/import', 'POST', { rows: [before[0], before[0]] }), /重复/)
})
test('周期预览使用计划时区、星期和有效日期，拒绝错误日期', () => {
  const d = createOperationsWorkspace(true).schedules[0].definition
  const runs = nextScheduleRuns({ ...d, startDate: '2026-11-16', endDate: '2026-11-17', time: '08:00' }, Date.parse('2026-11-15T12:00:00Z'))
  assert.deepEqual(runs, [Date.parse('2026-11-16T00:00:00Z'), Date.parse('2026-11-17T00:00:00Z')])
  assert.throws(() => nextScheduleRuns({ ...d, startDate: '2026-02-30' }), /日期/)
  assert.throws(() => nextScheduleRuns({ ...d, zone: 'Invalid/zone' }), /时区/)
  assert.equal(nextScheduleRuns({ ...d, startDate: '2029-01-01', endDate: '2029-12-31' }, Date.parse('2026-11-14T00:00:00Z')).length, 5)
})
test('计划演示手动执行的相同请求ID不重复创建记录', async () => {
  const state = createOperationsWorkspace(true), request = createOperationsDemoRequest(state)
  const a = await request('/schedules/s1/run', 'POST', { requestId: 'same' })
  const b = await request('/schedules/s1/run', 'POST', { requestId: 'same' })
  assert.equal(a.id, b.id); assert.equal(state.runs.length, 1); assert.equal(a.failedCount, 1)
})
test('设置校验覆盖静默参数、摘要、维护窗口、空闲阈值和日期', () => {
  const state = createOperationsWorkspace(true)
  assert.match(validateDraft('software', { ...state.software[0], silent: true }), /参数/)
  assert.match(validateDraft('files', { ...state.files[0], sha256: 'broken' }), /摘要/)
  assert.match(validateDraft('policies', { ...state.policies[0], idle: null }), /阈值/)
  assert.match(validateDraft('countdowns', { ...state.countdowns[0], date: '2026-02-30' }), /日期/)
  assert.match(validateDelivery('upgrades', { deviceIds: ['a'], timing: 'window', start: '18:00', end: '18:00' }), /窗口/)
  assert.equal(countdownDays('2027-01-01', '2026-12-31'), 1)
})
test('升级模拟遵守批次和失败暂停；失败重试不重复成功设备；任务保留快照', () => {
  const state = createOperationsWorkspace(true), item = state.upgrades[0]
  const task = createDemoTask('upgrades', item, { deviceIds: ['demo-d1','demo-d3','demo-d2'], timing: 'now', bandwidth: 10, validHours: 24, batchSize: 3, pauseOnFailure: true }, state.assets)
  item.version = '新版本'; assert.notEqual(task.snapshot.version, item.version)
  simulateTask(task, state.assets)
  assert.deepEqual(task.targets.map(t => t.state), ['演示完成','演示失败','待模拟'])
  simulateTask(task, state.assets); assert.equal(task.targets[2].attempts, 0)
  retryDemoTask(task); state.assets.find(d => d.id === 'demo-d3').online = true
  simulateTask(task, state.assets); assert.equal(task.status, '演示完成')
  assert.deepEqual(task.targets.map(t => t.attempts), [1,2,1])
  task.status = '已取消'; retryDemoTask(task); simulateTask(task, state.assets); assert.equal(task.status, '已取消')
})
