import { readCsv } from './patrol-settings.js'

export const weekdays = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
export const timetableHeader = ['教室', '星期', '课节', '科目', '授课人']
export const demoLessonDate = '2026-11-16'
export const clonePlan = plan => JSON.parse(JSON.stringify(plan))
export const lessonKey = lesson => `${lesson.roomId}|${lesson.day}|${lesson.periodId}`
export const validTime = value => /^([01]\d|2[0-3]):[0-5]\d$/.test(value || '')
export function validDate(value) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value || '')) return false
  const date = new Date(`${value}T00:00:00Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value
}
export function dayOfWeek(date) { return new Date(`${date}T00:00:00Z`).getUTCDay() || 7 }
export function defaultPeriods() {
  return [['08:30', '09:10'], ['09:20', '10:00'], ['10:20', '11:00'], ['11:10', '11:50'], ['14:00', '14:40'], ['14:50', '15:30']]
    .map(([start, end], index) => ({ id: `period-${index + 1}`, name: `第 ${index + 1} 节`, start, end }))
}
export function createTimetableState(demoMode, rooms = []) {
  if (!demoMode) return { plans: [] }
  const periods = defaultPeriods(), subjects = ['语文', '数学', '英语', '科学', '体育', '美术']
  const teachers = ['陈老师', '林老师', '周老师', '许老师', '何老师', '赵老师']
  const lessons = rooms.slice(0, 6).flatMap((room, roomIndex) => Array.from({ length: 5 }, (_, index) => index + 1).flatMap(day => periods.map((period, periodIndex) => ({ roomId: room.id, day, periodId: period.id, subject: subjects[(roomIndex + periodIndex + day - 1) % 6], teacher: teachers[(roomIndex + periodIndex + day - 1) % 6] }))))
  return { plans: [{ id: 'timetable-autumn', name: '2026 秋季学期', startDate: '2026-09-01', endDate: '2027-01-31', enabled: true, periods, profiles: [{ id: 'regular', name: '常规作息', periods }, { id: 'winter', name: '冬季备用作息', periods: defaultPeriods() }], roomProfiles: {}, lessons }] }
}
export function validatePeriods(periods) {
  if (!Array.isArray(periods) || !periods.length || periods.length > 12) return '请设置 1—12 个课节'
  const ids = new Set(), names = new Set()
  for (let index = 0; index < periods.length; index++) {
    const row = periods[index]
    if (!row.id || ids.has(row.id)) return '课节标识重复或缺失'
    ids.add(row.id)
    if (!row.name?.trim() || row.name.trim().length > 20) return '课节名称应为 1—20 个字符'
    if (names.has(row.name.trim())) return '课节名称不能重复'
    names.add(row.name.trim())
    if (!validTime(row.start) || !validTime(row.end) || row.start >= row.end) return `${row.name}：请填写有效的起止时间，结束须晚于开始`
    if (index && row.start < periods[index - 1].end) return `${row.name}：课节不能重叠，且须按时间顺序排列`
  }
  return ''
}
export function validateLessons(lessons, periods, rooms) {
  const slots = new Set(), teachers = new Map()
  for (const lesson of lessons) {
    if (!rooms.some(room => room.id === lesson.roomId)) return '课表关联的教室不存在'
    if (!Number.isInteger(lesson.day) || lesson.day < 1 || lesson.day > 7 || !periods.some(period => period.id === lesson.periodId)) return '星期或课节无效'
    if (!lesson.subject?.trim() || lesson.subject.trim().length > 30 || (lesson.teacher || '').trim().length > 40) return '科目应为 1—30 个字符，授课人不能超过 40 个字符'
    if (slots.has(lessonKey(lesson))) return '同一教室、星期和课节不能重复排课'
    slots.add(lessonKey(lesson))
    const teacher = lesson.teacher?.trim(), teacherKey = `${lesson.day}|${lesson.periodId}|${teacher}`
    if (teacher && teachers.has(teacherKey)) return `${teacher}在${weekdays[lesson.day - 1]}同一课节有授课冲突`
    if (teacher) teachers.set(teacherKey, lesson.roomId)
  }
  return ''
}
export function validateTimetable(plan, rooms, original) {
  if (!plan.name?.trim() || plan.name.trim().length > 40) return '计划名称应为 1—40 个字符'
  if (!validDate(plan.startDate) || !validDate(plan.endDate) || plan.startDate > plan.endDate) return '请选择有效的学期日期，结束不能早于开始'
  if (original && original.startDate !== plan.startDate) return '计划创建后不能修改开始日期'
  const profiles = timetableProfiles(plan)
  if (!profiles.length || profiles.length > 8 || new Set(profiles.map(p => p.id)).size !== profiles.length || new Set(profiles.map(p => p.name?.trim())).size !== profiles.length) return '请设置 1—8 套标识与名称唯一的作息'
  for (const profile of profiles) {
    if (!profile.id || !profile.name?.trim() || profile.name.trim().length > 30) return '作息名称应为 1—30 个字符'
    const error = validatePeriods(profile.periods)
    if (error) return `${profile.name}：${error}`
  }
  if (Object.entries(plan.roomProfiles || {}).some(([roomId, profileId]) => !rooms.some(r => r.id === roomId) || !profiles.some(p => p.id === profileId))) return '教室作息关联无效'
  return validatePlanLessons(plan, rooms)
}
export function timetableProfiles(plan) { return plan.profiles || [{ id: 'default', name: '默认作息', periods: plan.periods }] }
export function roomProfile(plan, roomId) { const profiles = timetableProfiles(plan); return profiles.find(p => p.id === plan.roomProfiles?.[roomId]) || profiles[0] }
export function validatePlanLessons(plan, rooms) {
  const slots = new Set(), teachers = []
  for (const lesson of plan.lessons) {
    const error = validateLessons([lesson], roomProfile(plan, lesson.roomId).periods, rooms)
    if (error) return error
    if (slots.has(lessonKey(lesson))) return '同一教室、星期和课节不能重复排课'
    slots.add(lessonKey(lesson))
    const period = roomProfile(plan, lesson.roomId).periods.find(p => p.id === lesson.periodId), teacher = lesson.teacher?.trim()
    if (teacher && teachers.some(t => t.teacher === teacher && t.day === lesson.day && t.start < period.end && period.start < t.end)) return `${teacher}在${weekdays[lesson.day - 1]}的实际授课时间冲突（含跨作息）`
    if (teacher) teachers.push({ teacher, day: lesson.day, start: period.start, end: period.end })
  }
  return ''
}
export function activateTimetable(state, id, rooms) {
  const plan = state.plans.find(row => row.id === id)
  if (!plan) return '计划不存在'
  const error = validateTimetable(plan, rooms)
  if (error) return error
  if (!plan.lessons.length) return '请先录入至少一节课程'
  state.plans.forEach(row => { row.enabled = row.id === id })
  return ''
}
export function resolveLesson(state, date, time, mode = 'current') {
  const plan = state.plans.find(row => row.enabled)
  if (!plan || !validDate(date) || !validTime(time) || date < plan.startDate || date > plan.endDate) return null
  const choose = periods => { const current = periods.find(p => p.start <= time && time < p.end), next = periods.find(p => p.start > time); return mode === 'next' ? next : current || next }
  const profiles = timetableProfiles(plan), day = dayOfWeek(date)
  const bound = new Set([profiles[0].id, ...Object.values(plan.roomProfiles || {})])
  const available = profiles.filter(p => bound.has(p.id)).map(p => choose(p.periods)).filter(Boolean)
  if (!available.length) return null
  const lessons = plan.lessons.filter(row => row.day === day && choose(roomProfile(plan,row.roomId).periods)?.id === row.periodId)
  const period = choose(profiles[0].periods) || available[0]
  const usedProfiles = new Set(lessons.map(row => roomProfile(plan,row.roomId).id))
  return { plan, period, day, upcoming: period.start > time, multiProfile: usedProfiles.size > 1, lessons }
}
export function mergeLessons(existing, incoming) {
  const replaced = new Set(incoming.map(lessonKey))
  return [...existing.filter(row => !replaced.has(lessonKey(row))), ...incoming]
}
export function parseTimetableCsv(source, plan, rooms, roomId = '') {
  const fail = message => ({ rows: [], errors: [message] })
  if (new TextEncoder().encode(source).byteLength > 1024 * 1024) return fail('CSV 文件不能超过 1 MB')
  let records
  try { records = readCsv(source) } catch (error) { return fail(error.message) }
  if (!records.length || records[0].cells.length !== 5 || !timetableHeader.every((name, index) => records[0].cells[index] === name)) return fail('标题行应为：' + timetableHeader.join(','))
  if (records.length < 2 || records.length > 2001) return fail('请导入 1—2000 条课程')
  const rows = [], errors = []
  for (const record of records.slice(1)) {
    const [roomName, weekday, periodName, subject, teacher] = record.cells
    const matches = rooms.filter(room => (room.name || room.sn) === roomName)
    const periodMatches = roomProfile(plan, matches[0]?.id).periods.filter(period => period.name === periodName)
    const row = { roomId: matches.length === 1 ? matches[0].id : '', day: weekdays.indexOf(weekday) + 1, periodId: periodMatches.length === 1 ? periodMatches[0].id : '', subject, teacher }
    const error = record.cells.length !== 5 ? '应包含五列' : !row.roomId ? '教室不存在或重名' : roomId && roomId !== row.roomId ? '本班导入不能包含其他教室' : validatePlanLessons({ ...plan, lessons: [...rows, row] }, rooms)
    if (error) errors.push(`第 ${record.line} 行：${error}`)
    else rows.push(row)
  }
  const error = errors.length ? '' : validatePlanLessons({ ...plan, lessons: mergeLessons(plan.lessons, rows) }, rooms)
  if (error) errors.push(error)
  return { rows, errors }
}
export function timetableCsv(plan, rooms, roomId = '') {
  const escape = value => '"' + String(value || '').replaceAll('"', '""') + '"'
  const rows = plan.lessons.filter(row => !roomId || row.roomId === roomId).map(row => [rooms.find(room => room.id === row.roomId)?.name || rooms.find(room => room.id === row.roomId)?.sn, weekdays[row.day - 1], roomProfile(plan,row.roomId).periods.find(period => period.id === row.periodId)?.name, row.subject, row.teacher])
  return '\ufeff' + [timetableHeader, ...rows].map(row => row.map(escape).join(',')).join('\r\n')
}
