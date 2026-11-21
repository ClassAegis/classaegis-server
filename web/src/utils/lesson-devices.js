// 设备通过持久化资产的教室归属匹配课程，不用设备ID冒充教室ID。
export function lessonDevices(devices, items) {
  const lessons = new Map(items.map(item => [item.lesson.roomId, item]))
  return devices.flatMap(device => {
    const item = lessons.get(device.placeId)
    return item ? [{ ...device, lesson: item.lesson.subject, teacher: item.lesson.teacher, period: item.period, upcoming: item.upcoming }] : []
  })
}
