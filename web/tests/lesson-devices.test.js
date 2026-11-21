import test from 'node:test'
import assert from 'node:assert/strict'
import { lessonDevices } from '../src/utils/lesson-devices.js'

test('真实点播按资产教室归属关联，保留离线设备，不补造授课人', () => {
  const devices = [{ id: 'device-a', placeId: 'room-a', online: false }, { id: 'room-a', placeId: '' }, { id: 'device-b', placeId: 'room-b' }]
  const items = [{ lesson: { roomId: 'room-a', subject: '语文', teacher: '' }, period: { name: '第一节' }, upcoming: true }]
  assert.deepEqual(lessonDevices(devices, items), [{ ...devices[0], lesson: '语文', teacher: '', period: items[0].period, upcoming: true }])
  assert.deepEqual(lessonDevices(devices, []), [])
})
