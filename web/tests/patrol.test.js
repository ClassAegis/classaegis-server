import test from 'node:test'
import assert from 'node:assert/strict'
import { demoRooms, filterRooms, seedRecords, validatePlan, watermarkText } from '../src/utils/patrol.js'

test('巡视筛选组合年级、在线、科目和授课人', () => {
  const rows = filterRooms(demoRooms, { group: 'building-1', status: 'online', subject: '语文', teacher: '陈老师' })
  assert.deepEqual(rows.map(row => row.sn), ['CLASS-001', 'CLASS-005'])
  assert.equal(filterRooms(demoRooms, { query: ' class-024 ' })[0].online, false)
  assert.equal(filterRooms(demoRooms, { query: '不存在' }).length, 0)
})
test('计划拒绝空教室、无执行日、无效时间及逆向时间', () => {
  const valid = { name: '巡视', roomIds: ['preview-0'], days: [1], start: '08:30', end: '09:10' }
  assert.equal(validatePlan(valid), '')
  for (const value of [{ name: ' ' }, { roomIds: [] }, { days: [] }, { start: '25:00' }, { end: '08:30' }, { end: '07:00' }]) assert.notEqual(validatePlan({ ...valid, ...value }), '')
})
test('水印开关组合与样例记录明确分离', () => {
  assert.equal(watermarkText({ text: '校内使用', identity: true, ip: false }, '管理员'), '校内使用 · 管理员')
  assert.equal(watermarkText({ text: '', identity: false, plan: true }, '管理员', '早间计划'), '早间计划')
  assert.equal(seedRecords().every(row => row.sample === true), true)
  const first = seedRecords(); first.pop(); assert.equal(seedRecords().length, 3)
})
