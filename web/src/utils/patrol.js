export const patrolTabs = [
  ['live', '设备巡视'], ['lesson', '点播巡视'], ['records', '巡视记录'], ['logs', '巡视日志'], ['plans', '自动巡视计划'],
]
export const recordTypes = ['巡视截图', '巡视录制', '巡视备注', '发布消息', '教学评价', '远程喊话', '基础指令', '远程控制']
export const demoRooms = Array.from({ length: 24 }, (_, index) => ({
  id: `preview-${index}`, name: `${index < 12 ? '一' : '二'}年级 ${index % 12 + 1} 班`,
  sn: `CLASS-${String(index + 1).padStart(3, '0')}`, groupId: index < 12 ? 'building-1' : 'building-2',
  online: ![3, 8, 11, 18, 23].includes(index), lesson: ['语文', '数学', '英语', '科学'][index % 4],
  teacher: ['陈老师', '林老师', '周老师', '许老师'][index % 4], theme: index % 3,
}))
export function filterRooms(rooms, { query = '', group = '', status = 'all', subject = '', teacher = '' }) {
  const needle = query.trim().toLowerCase()
  return rooms.filter(room => (!group || room.groupId === group)
    && (status === 'all' || room.online === (status === 'online'))
    && (!subject || room.lesson === subject) && (!teacher || room.teacher === teacher)
    && `${room.name || ''} ${room.sn || ''} ${room.teacher || ''}`.toLowerCase().includes(needle))
}
export function seedRecords() {
  return [
    { id: 'sample-note', roomId: 'preview-0', roomName: '一年级 1 班', type: '巡视备注', content: '课堂秩序良好，小组讨论参与积极。', operator: '演示管理员', at: Date.now() - 240000, sample: true },
    { id: 'sample-evaluation', roomId: 'preview-1', roomName: '一年级 2 班', type: '教学评价', content: '问题设置有层次，建议增加学生展示时间。', score: 4, operator: '演示管理员', at: Date.now() - 420000, sample: true },
    { id: 'sample-message', roomId: 'preview-2', roomName: '一年级 3 班', type: '发布消息', content: '请同学们保持安静，有序开展自习。', mode: '置顶消息', operator: '演示管理员', at: Date.now() - 600000, sample: true },
  ]
}
export function validatePlan(plan) {
  if (!plan.name?.trim()) return '请输入计划名称'
  if (!plan.roomIds?.length) return '请至少选择一间教室'
  if (!plan.days?.length) return '请至少选择一个执行日'
  if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(plan.start || '') || !/^([01]\d|2[0-3]):[0-5]\d$/.test(plan.end || '')) return '请填写有效的起止时间'
  if (plan.start >= plan.end) return '结束时间必须晚于开始时间'
  return ''
}
export function watermarkText(settings, identity, planName = '手动巡视', now = Date.now()) {
  const timestamp = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false }).format(new Date(now))
  return [settings.text, settings.identity && identity, settings.timestamp && timestamp, settings.ip && '演示 IP · 192.0.2.10', settings.plan && planName].filter(Boolean).join(' · ')
}
export function downloadFile(name, body, type = 'application/json;charset=utf-8') {
  const url = URL.createObjectURL(new Blob([body], { type }))
  const link = document.createElement('a')
  link.href = url; link.download = name; link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
