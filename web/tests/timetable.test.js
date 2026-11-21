import test from 'node:test'
import assert from 'node:assert/strict'
import { demoRooms } from '../src/utils/patrol.js'
import { activateTimetable, clonePlan, createTimetableState, defaultPeriods, mergeLessons, parseTimetableCsv, resolveLesson, timetableCsv, timetableHeader, validDate, validateLessons, validatePeriods, validateTimetable } from '../src/utils/timetable.js'

const makeState = () => createTimetableState(true, demoRooms)
const lesson = (roomId = 'preview-0', teacher = '测试老师') => ({ roomId, day: 1, periodId: 'period-1', subject: '语文', teacher })
const header = timetableHeader.join(',') + '\n'

test('演示种子无教师撞课，真实模式没有示例计划，会话彼此隔离', () => {
  const state = makeState()
  assert.equal(validateTimetable(state.plans[0], demoRooms), '')
  assert.equal(state.plans[0].lessons.length, 180)
  state.plans[0].lessons.pop()
  assert.equal(makeState().plans[0].lessons.length, 180)
  assert.deepEqual(createTimetableState(false, demoRooms), { plans: [] })
})
test('仅一个计划可启用，空课表和无效计划不会停掉当前计划', () => {
  const state = makeState(), copy = { ...clonePlan(state.plans[0]), id: 'copy', enabled: false }
  state.plans.push(copy)
  assert.equal(activateTimetable(state, copy.id, demoRooms), '')
  assert.equal(state.plans.filter(row => row.enabled).length, 1)
  assert.equal(state.plans[0].enabled, false)
  assert.ok(activateTimetable(state, 'missing', demoRooms))
  state.plans[0].lessons = []
  assert.match(activateTimetable(state, state.plans[0].id, demoRooms), /至少/)
  assert.equal(copy.enabled, true)
})
test('学期日期校验拒绝不存在日期、倒序和开始日期修改', () => {
  const original = makeState().plans[0]
  for (const date of ['2026-02-29', '2026-13-01', '2026-2-01', 'bad']) assert.equal(validDate(date), false)
  assert.equal(validDate('2028-02-29'), true)
  assert.match(validateTimetable({ ...original, startDate: '2026-09-02' }, demoRooms, original), /不能修改/)
  assert.match(validateTimetable({ ...original, endDate: '2026-08-31' }, demoRooms), /日期/)
})
test('课节校验拒绝重叠、倒序、重名、重复ID与异常时间，允许首尾相接', () => {
  const periods = defaultPeriods()
  assert.equal(validatePeriods(periods), '')
  for (const mutation of [{ start: '09:00' }, { end: '08:00' }, { start: '24:00' }, { name: periods[0].name }, { id: periods[0].id }]) {
    const draft = clonePlan(periods); Object.assign(draft[1], mutation)
    assert.ok(validatePeriods(draft))
  }
  const touching = clonePlan(periods); touching[1].start = touching[0].end
  assert.equal(validatePeriods(touching), '')
  assert.ok(validatePeriods([]))
})
test('课程校验阻止教室重复和跨教室同教师撞课，允许不同课节和未填写老师', () => {
  const periods = defaultPeriods()
  assert.match(validateLessons([lesson(), lesson()], periods, demoRooms), /重复/)
  assert.match(validateLessons([lesson(), lesson('preview-1')], periods, demoRooms), /冲突/)
  assert.equal(validateLessons([lesson(), { ...lesson('preview-1'), periodId: 'period-2' }], periods, demoRooms), '')
  assert.equal(validateLessons([lesson('preview-0', ''), lesson('preview-1', '')], periods, demoRooms), '')
  for (const mutation of [{ roomId: 'missing' }, { day: 0 }, { day: 8 }, { periodId: 'bad' }, { subject: '' }]) assert.ok(validateLessons([{ ...lesson(), ...mutation }], periods, demoRooms))
})
test('点播在课内、课间、上课前、放学后、周末及学期外按实际课表解析', () => {
  const state = makeState()
  const current = resolveLesson(state, '2026-11-16', '09:30')
  assert.equal(current.period.id, 'period-2'); assert.equal(current.lessons.length, 6)
  assert.equal(resolveLesson(state, '2026-11-16', '09:30', 'next').period.id, 'period-3')
  assert.equal(resolveLesson(state, '2026-11-16', '09:10').period.id, 'period-2')
  assert.equal(resolveLesson(state, '2026-11-16', '08:00').upcoming, true)
  assert.equal(resolveLesson(state, '2026-11-16', '15:30'), null)
  assert.equal(resolveLesson(state, '2026-11-16', '15:00', 'next'), null)
  assert.equal(resolveLesson(state, '2026-11-14', '09:30').lessons.length, 0)
  assert.equal(resolveLesson(state, '2026-08-31', '09:30'), null)
  assert.equal(resolveLesson(state, '2026-11-16', 'bad'), null)
  state.plans[0].enabled = false
  assert.equal(resolveLesson(state, '2026-11-16', '09:30'), null)
})
test('CSV支持中文引号和往返导出，按格覆盖，保留其他课程', () => {
  const plan = makeState().plans[0]
  const result = parseTimetableCsv(header + '一年级 1 班,周一,第 1 节,"综合,""探究""",新老师', plan, demoRooms)
  assert.deepEqual(result.errors, [])
  assert.equal(result.rows[0].subject, '综合,"探究"')
  const merged = mergeLessons(plan.lessons, result.rows)
  assert.equal(merged.length, plan.lessons.length)
  assert.equal(merged.find(row => row.roomId === 'preview-0' && row.day === 1 && row.periodId === 'period-1').teacher, '新老师')
  const csv = timetableCsv({ ...plan, lessons: merged }, demoRooms)
  assert.equal(csv.charCodeAt(0), 0xfeff)
  const restored = parseTimetableCsv(csv, { ...plan, lessons: [] }, demoRooms)
  assert.deepEqual(restored.errors, [])
  assert.equal(restored.rows.length, 180)
  assert.equal(parseTimetableCsv(timetableCsv(plan, demoRooms, 'preview-0'), { ...plan, lessons: [] }, demoRooms, 'preview-0').rows.length, 30)
})
test('CSV错误返回行号，整批不会改动原计划；检测与保留课程的教师冲突', () => {
  const plan = makeState().plans[0], before = clonePlan(plan)
  const conflictTeacher = plan.lessons.find(row => row.roomId === 'preview-1' && row.day === 1 && row.periodId === 'period-1').teacher
  for (const csv of [header + '不存在,周一,第 1 节,语文,新老师', header + '一年级 1 班,星期八,第 1 节,语文,新老师', header + '一年级 1 班,周一,第 1 节,语文', header + '一年级 1 班,周一,第 1 节,语文,新老师\n一年级 1 班,周一,第 1 节,数学,新老师']) assert.match(parseTimetableCsv(csv, plan, demoRooms).errors[0], /第 \d+ 行/)
  assert.match(parseTimetableCsv(header + `一年级 1 班,周一,第 1 节,语文,${conflictTeacher}`, plan, demoRooms).errors[0], /冲突/)
  assert.match(parseTimetableCsv(header + '一年级 2 班,周一,第 1 节,语文,新老师', plan, demoRooms, 'preview-0').errors[0], /其他教室/)
  assert.ok(parseTimetableCsv(header, plan, demoRooms).errors.length)
  assert.ok(parseTimetableCsv('错,标题', plan, demoRooms).errors.length)
  assert.match(parseTimetableCsv('中'.repeat(400000), plan, demoRooms).errors[0], /1 MB/)
  assert.match(parseTimetableCsv(header + '一年级 1 班,周一,第 1 节,语文,新老师\n'.repeat(2001), plan, demoRooms).errors[0], /2000/)
  assert.deepEqual(plan, before)
})
