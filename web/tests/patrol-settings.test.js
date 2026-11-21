import test from 'node:test'
import assert from 'node:assert/strict'
import { cameraCsvHeader, cameraCsvTemplate, createPatrolSettings, parseCameraCsv, validateCamera } from '../src/utils/patrol-settings.js'
import { demoRooms } from '../src/utils/patrol.js'

const header = cameraCsvHeader.join(',') + '\n'
test('CSV 解析支持 BOM、中文、引号内逗号、双引号转义与空行', () => {
  assert.equal(parseCameraCsv(cameraCsvTemplate, demoRooms).rows.length, 1)
  const result = parseCameraCsv('\ufeff' + header + '"前置,""测试""",一年级 1 班,192.0.2.31,554,rtsp://192.0.2.31/live\r\n\r\n', demoRooms)
  assert.deepEqual(result.errors, [])
  assert.equal(result.rows[0].name, '前置,"测试"')
})
test('CSV 拒绝坏标题、错列、引号未闭合、未知教室和无效端口，返回行号', () => {
  for (const source of ['a,b,c\n1,2,3', '"' + cameraCsvHeader.join(',') + '"\n前置,一年级 1 班,192.0.2.31,554,', header, header + '"未闭合', header + '前置,未知教室,192.0.2.31,554,', header + '前置,一年级 1 班,192.0.2.31,65536,', header + '前置,一年级 1 班,192.0.2.31,554']) assert.ok(parseCameraCsv(source, demoRooms).errors.length)
  const result = parseCameraCsv(header + '前置,一年级 1 班,192.0.2.31,554,\n后置,未知,192.0.2.32,554,', demoRooms)
  assert.equal(result.rows.length, 1)
  assert.match(result.errors[0], /第 3 行/)
})
test('CSV 拒绝与已有配置及批内重复；限制文件与记录数', () => {
  const row = '前置,一年级 1 班,192.0.2.31,554,rtsp://192.0.2.31/live\n'
  const first = parseCameraCsv(header + row, demoRooms)
  assert.match(parseCameraCsv(header + row, demoRooms, first.rows).errors[0], /已存在/)
  assert.match(parseCameraCsv(header + row + row, demoRooms).errors[0], /已存在/)
  assert.match(parseCameraCsv('x'.repeat(1024 * 1024 + 1), demoRooms).errors[0], /1 MB/)
  assert.match(parseCameraCsv('中'.repeat(400000), demoRooms).errors[0], /1 MB/)
  assert.match(parseCameraCsv(header + row.repeat(501), demoRooms).errors[0], /500/)
})
test('表单验证拒绝错误 IP、无效协议和嵌入凭据，允许 IPv6 与更新同一记录', () => {
  const camera = { id: 'same', name: '前置', roomId: demoRooms[0].id, host: '192.0.2.31', port: 554, stream: '' }
  assert.equal(validateCamera(camera, demoRooms, [camera]), '')
  for (const value of [{ host: '999.1.2.3' }, { host: 'bad/path' }, { host: 'a..b' }, { host: 'a.-b' }, { port: 1.5 }, { stream: 'https://example.com/live' }, { stream: 'rtsp://user:pass@example.com/live' }]) assert.ok(validateCamera({ ...camera, ...value }, demoRooms))
  assert.equal(validateCamera({ ...camera, host: '2001:db8::1', stream: 'rtsp://[2001:db8::1]/live' }, demoRooms), '')
})
test('真实模式不产生已接入设备状态；会话实例相互隔离', () => {
  const real = createPatrolSettings(false)
  assert.equal(real.edge.connected, false)
  assert.deepEqual(real.cameras, [])
  const demo = createPatrolSettings(true)
  demo.watermark.text = '已修改'; demo.cameras.pop()
  assert.notEqual(createPatrolSettings(true).watermark.text, demo.watermark.text)
  assert.equal(createPatrolSettings(true).cameras.length, 2)
})
