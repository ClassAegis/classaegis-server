import test from 'node:test'
import assert from 'node:assert/strict'
import { buildConfigPatch, configDiff, normalize, supports, validateNotification } from '../src/utils/campus.js'

const form = { volumeEnabled: false, volume: 65, mutedEnabled: false, muted: false, modeEnabled: false, defaultMode: 'normal', ttlEnabled: false, ttlSeconds: 30, quietEnabled: false, timeZone: 'Asia/Shanghai', quietHours: [] }
test('仅勾选字段进入 patch，false 与零不会被丢弃', () => {
  assert.deepEqual(buildConfigPatch({ ...form, volumeEnabled: true, volume: 0, mutedEnabled: true }), { audio: { volume: 0, muted: false } })
  assert.throws(() => buildConfigPatch(form), /至少勾选/)
})
test('清空静默时段是明确变更，未选择时不提交', () => {
  assert.deepEqual(buildConfigPatch({ ...form, quietEnabled: true }), { notifications: { timeZone: 'Asia/Shanghai', quietHours: [] } })
})
test('跨午夜有效，相同时刻与不合法时区被拒绝', () => {
  assert.deepEqual(buildConfigPatch({ ...form, quietEnabled: true, quietHours: [{ start: '23:00', end: '06:00' }] }).notifications.quietHours, [{ start: '23:00', end: '06:00' }])
  assert.throws(() => buildConfigPatch({ ...form, quietEnabled: true, quietHours: [{ start: '08:00', end: '08:00' }] }), /时段/)
  assert.throws(() => buildConfigPatch({ ...form, quietEnabled: true, timeZone: 'bad-zone' }), /时区/)
})
test('无效音量与时长不能生成预览', () => {
  assert.throws(() => buildConfigPatch({ ...form, volumeEnabled: true, volume: 101 }), /音量/)
  assert.throws(() => buildConfigPatch({ ...form, ttlEnabled: true, ttlSeconds: null }), /时长/)
})
test('差异预览保留零、布尔值与数组清空，过滤未变化字段', () => {
  const before = { audio: { volume: 65, muted: false }, notifications: { quietHours: [{ start: '08:00', end: '08:45' }] } }
  const after = { audio: { volume: 0, muted: false }, notifications: { quietHours: [] } }
  const result = configDiff(before, after, true)
  assert.equal(result.length, 2); assert.equal(result[0].after, '0%'); assert.equal(result[1].after, '无静默时段')
})
test('Unicode 标题按字符检查，并拒绝空正文和 NUL', () => {
  const notice = { title: '😀'.repeat(120), body: '请检查设备', priority: 'NORMAL', mode: 'normal', ttlSeconds: 30, expiresMinutes: 60 }
  assert.doesNotThrow(() => validateNotification(notice, ['a']))
  assert.throws(() => validateNotification({ ...notice, title: '😀'.repeat(121) }, ['a']), /标题/)
  assert.throws(() => validateNotification({ ...notice, body: ' ' }, ['a']), /正文/)
  assert.throws(() => validateNotification({ ...notice, body: 'a\0b' }, ['a']), /正文/)
  assert.throws(() => validateNotification(notice, []), /设备/)
})
test('能力必须显式声明，支持后端 JSON 字符串或数组', () => {
  assert.equal(supports({ capabilities: '["SEND_MESSAGE"]' }, 'SEND_MESSAGE'), true)
  assert.equal(supports({ capabilities: ['DIAGNOSTICS_COLLECT'] }, 'SEND_MESSAGE'), false)
  assert.equal(supports({}, 'SEND_MESSAGE'), false)
})
test('后端 snake_case 结构归一化且不修改原始数据', () => {
  const source = { deliveries: [{ command_status: 'SUCCESS', device_id: 'a' }], acknowledged_count: 0 }
  assert.deepEqual(normalize(source), { deliveries: [{ commandStatus: 'SUCCESS', deviceId: 'a' }], acknowledgedCount: 0 })
  assert.equal(source.deliveries[0].command_status, 'SUCCESS')
})
