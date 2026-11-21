import { readCsv } from './patrol-settings.js'
import { validTime } from './timetable.js'

export const accessActions = { view: '查看画面', listen: '监听', control: '远程控制', talk: '喊话', capture: '截图', evaluate: '教学评价' }
export const teachingKinds = { courses: '课程', teachers: '教师', students: '学生', walkingGroups: '走班分组' }
const id = () => crypto.randomUUID()
export const copy = value => JSON.parse(JSON.stringify(value))
export function createTeachingWorkspace(demo = false, rooms = []) {
  const names = ['陈老师', '林老师', '周老师', '许老师', '何老师', '赵老师']
  const subjects = ['语文', '数学', '英语', '科学', '体育', '美术']
  return {
    teachers: demo ? names.map((name, i) => ({ id: `teacher-${i}`, code: `T00${i + 1}`, name, subject: subjects[i], roomIds: rooms.slice(i, i + 2).map(r => r.id) })) : [],
    courses: demo ? subjects.map((subject, i) => ({ id: `course-${i}`, code: `C00${i + 1}`, name: `${subject}拓展`, subject, teacherId: `teacher-${i}`, capacity: 30 })) : [],
    students: demo ? Array.from({ length: 18 }, (_, i) => ({ id: `student-${i}`, code: `S${String(i + 1).padStart(3, '0')}`, name: `示例学生${i + 1}`, className: rooms[Math.floor(i / 6)]?.name || '示例班级' })) : [],
    walkingGroups: demo && rooms.length ? [{ id: 'walk-1', code: 'W001', name: '科学探究 A 班', courseId: 'course-3', teacherId: 'teacher-3', roomId: rooms[0].id, studentIds: ['student-0', 'student-1', 'student-6'], day: 3, start: '16:00', end: '16:40', capacity: 20 }] : [],
    grants: demo ? [{ id: 'grant-1', teacherId: 'teacher-0', roomIds: rooms.slice(0, 2).map(r => r.id), actions: ['view', 'capture', 'evaluate'], expiresAt: '2027-01-31T23:59:59+08:00', source: '手动授权' }, { id: 'grant-2', teacherId: 'teacher-1', roomIds: rooms.slice(1, 3).map(r => r.id), actions: ['view', 'listen'], expiresAt: '2027-01-31T23:59:59+08:00', source: '手动授权' }] : [],
    applications: demo ? [{ id: 'request-1', teacherId: 'teacher-2', roomIds: rooms.slice(2, 4).map(r => r.id), actions: ['view', 'evaluate'], reason: '英语教研组听课', expiresAt: '2026-12-31T18:00:00+08:00', status: 'pending', at: Date.now() - 3600000 }] : [],
    accessAudit: [], remoteSessions: [], mediaFiles: [],
    runtime: { offline: 'skip', recovery: 'skip-expired', concurrency: 4, timeout: 60 },
    mobile: { enabled: true, teachingOnly: true, allowControl: false },
  }
}
export function validateTeachingEntity(kind, value, state, rooms) {
  if (!value.name?.trim() || value.name.trim().length > 40) return '名称应为 1—40 个字符'
  if (!/^[A-Za-z0-9_-]{1,30}$/.test(value.code || '')) return '编号应为 1—30 位字母、数字、下划线或短横线'
  if (state[kind].some(r => r.id !== value.id && r.code === value.code)) return '编号已存在'
  if (kind === 'teachers') {
    if (!value.subject?.trim()) return '请填写任教学科'
    if (!Array.isArray(value.roomIds) || value.roomIds.some(r => !rooms.some(room => room.id === r))) return '任教教室无效'
  }
  if (kind === 'students' && (!value.className?.trim() || value.className.trim().length > 40)) return '行政班级应为 1—40 个字符'
  if (kind === 'courses' || kind === 'walkingGroups') {
    if (!state.teachers.some(t => t.id === value.teacherId)) return '请选择存在的教师'
    if (!Number.isInteger(value.capacity) || value.capacity < 1 || value.capacity > 300) return '容量应为 1—300 人'
  }
  if (kind === 'courses' && !value.subject?.trim()) return '请填写课程学科'
  if (kind === 'walkingGroups') {
    const course = state.courses.find(c => c.id === value.courseId)
    if (!course) return '请选择存在的课程'
    if (!rooms.some(r => r.id === value.roomId)) return '请选择存在的教室'
    if (!Number.isInteger(value.day) || value.day < 1 || value.day > 7 || !validTime(value.start) || !validTime(value.end) || value.start >= value.end) return '请选择有效星期和起止时间'
    if (!Array.isArray(value.studentIds) || new Set(value.studentIds).size !== value.studentIds.length || value.studentIds.some(s => !state.students.some(r => r.id === s))) return '学生不存在或重复'
    if (value.studentIds.length > Math.min(course.capacity, value.capacity)) return '选课人数超过分组或课程容量'
    if (state.walkingGroups.some(g => g.id !== value.id && g.day === value.day && g.start < value.end && value.start < g.end && (g.teacherId === value.teacherId || g.roomId === value.roomId || g.studentIds.some(s => value.studentIds.includes(s))))) return '与已有走班的教师、教室或学生时间冲突'
  }
  if (kind === 'courses' && state.walkingGroups.some(g => g.courseId === value.id && g.studentIds.length > value.capacity)) return '课程容量不能小于已选课人数'
  return ''
}
export function saveTeachingEntity(kind, value, state, rooms) {
  const error = validateTeachingEntity(kind, value, state, rooms)
  if (error) return error
  const row = { ...copy(value), id: value.id || id(), name: value.name.trim() }
  const index = state[kind].findIndex(r => r.id === row.id)
  if (index < 0) state[kind].push(row)
  else state[kind].splice(index, 1, row)
  return ''
}
export function teachingDeleteReason(kind, row, state) {
  if (kind === 'teachers' && (state.courses.some(c => c.teacherId === row.id) || state.walkingGroups.some(g => g.teacherId === row.id) || state.grants.some(g => g.teacherId === row.id) || state.applications.some(a => a.teacherId === row.id))) return '该教师已关联课程、走班或巡视权限，请先解除关联'
  if (kind === 'courses' && state.walkingGroups.some(g => g.courseId === row.id)) return '课程已被走班引用'
  if (kind === 'students' && state.walkingGroups.some(g => g.studentIds.includes(row.id))) return '学生已加入走班，请先移出分组'
  return ''
}
const headers = { courses: ['编号', '名称', '学科', '教师编号', '容量'], teachers: ['编号', '名称', '学科', '教室编号（分号分隔）'], students: ['编号', '名称', '行政班级'], walkingGroups: ['编号', '名称', '课程编号', '教师编号', '教室编号', '星期', '开始', '结束', '容量', '学生编号（分号分隔）'] }
export function teachingCsv(kind, state, rooms, template = false) {
  let rows = state[kind].map(r => kind === 'teachers' ? [r.code, r.name, r.subject, r.roomIds.map(x => rooms.find(t => t.id === x)?.sn).join(';')]
    : kind === 'courses' ? [r.code, r.name, r.subject, state.teachers.find(t => t.id === r.teacherId)?.code, r.capacity]
      : kind === 'students' ? [r.code, r.name, r.className]
        : [r.code, r.name, state.courses.find(c => c.id === r.courseId)?.code, state.teachers.find(t => t.id === r.teacherId)?.code, rooms.find(t => t.id === r.roomId)?.sn, r.day, r.start, r.end, r.capacity, r.studentIds.map(x => state.students.find(t => t.id === x)?.code).join(';')])
  if (template) rows = []
  const escape = v => `"${String(v ?? '').replace(/^[=+@-]/, m => `'${m}`).replaceAll('"', '""')}"`
  return '\ufeff' + [headers[kind], ...rows].map(r => r.map(escape).join(',')).join('\r\n')
}
export function parseTeachingCsv(kind, source, state, rooms) {
  const rows = [], errors = []
  let records
  try { records = readCsv(source) } catch (e) { return { rows, errors: [e.message] } }
  if (!records[0] || records[0].cells.join('|') !== headers[kind].join('|')) return { rows, errors: ['标题与模板不符，请重新下载对应模板'] }
  if (records.length < 2 || records.length > 2001) return { rows, errors: ['请导入 1—2000 行数据'] }
  const draft = copy(state), split = s => s ? s.split(';').map(x => x.trim()) : []
  for (const record of records.slice(1)) {
    const c = record.cells
    const row = { id: '', code: c[0], name: c[1] }
    if (kind === 'teachers') Object.assign(row, { subject: c[2], roomIds: split(c[3]).map(sn => rooms.find(r => r.sn === sn)?.id || `missing:${sn}`) })
    if (kind === 'courses') Object.assign(row, { subject: c[2], teacherId: state.teachers.find(t => t.code === c[3])?.id, capacity: Number(c[4]) })
    if (kind === 'students') row.className = c[2]
    if (kind === 'walkingGroups') Object.assign(row, { courseId: state.courses.find(t => t.code === c[2])?.id, teacherId: state.teachers.find(t => t.code === c[3])?.id, roomId: rooms.find(r => r.sn === c[4])?.id, day: Number(c[5]), start: c[6], end: c[7], capacity: Number(c[8]), studentIds: split(c[9]).map(code => state.students.find(t => t.code === code)?.id || `missing:${code}`) })
    const error = c.length !== headers[kind].length ? '列数不正确' : saveTeachingEntity(kind, row, draft, rooms)
    if (error) errors.push(`第 ${record.line} 行：${error}`)
    else rows.push(row)
  }
  return { rows, errors }
}
export function commitTeachingImport(kind, rows, state, rooms) {
  const draft = copy(state)
  for (const row of rows) { const error = saveTeachingEntity(kind, row, draft, rooms); if (error) return error }
  state[kind] = draft[kind]
  return ''
}
export function validateGrant(grant, state, rooms, now = Date.now()) {
  if (!state.teachers.some(t => t.id === grant.teacherId)) return '请选择有效教师'
  if (!grant.roomIds?.length || grant.roomIds.some(id => !rooms.some(r => r.id === id))) return '请至少选择一间有效教室'
  if (!grant.actions?.includes('view') || grant.actions.some(a => !accessActions[a])) return '授权必须包含查看画面，且权限项须有效'
  const expiry = Date.parse(grant.expiresAt)
  if (!Number.isFinite(expiry) || expiry <= now) return '授权到期时间必须晚于当前时间'
  return ''
}
export function auditAccess(state, action, detail) { state.accessAudit.unshift({ id: id(), at: Date.now(), action, detail, operator: '演示管理员' }); state.accessAudit.splice(200) }
export function saveGrant(grant, state, rooms, now = Date.now()) {
  const error = validateGrant(grant, state, rooms, now)
  if (error) return error
  const row = { ...copy(grant), id: grant.id || id(), source: grant.source || '手动授权' }
  const index = state.grants.findIndex(g => g.id === row.id)
  if (index < 0) state.grants.push(row)
  else state.grants.splice(index, 1, row)
  auditAccess(state, '保存授权', `${state.teachers.find(t => t.id === row.teacherId).name} · ${row.roomIds.length} 间教室 · ${row.actions.map(a => accessActions[a]).join('、')}`)
  return ''
}
export function decideApplication(state, requestId, approved, reason, rooms, now = Date.now()) {
  const request = state.applications.find(r => r.id === requestId)
  if (!request || request.status !== 'pending') return '该申请已处理或不存在'
  if (!approved && !reason?.trim()) return '请填写驳回原因'
  if (approved) { const error = saveGrant({ teacherId: request.teacherId, roomIds: request.roomIds, actions: request.actions, expiresAt: request.expiresAt, source: '申请审核' }, state, rooms, now); if (error) return error }
  Object.assign(request, { status: approved ? 'approved' : 'rejected', reason: reason?.trim() || request.reason, decidedAt: now })
  auditAccess(state, approved ? '通过申请' : '驳回申请', `${request.teacherId} · ${reason || request.reason}`)
  return ''
}
export function hasTeachingAccess(state, teacherId, roomId, action, now = Date.now()) {
  return state.grants.some(g => g.teacherId === teacherId && g.roomIds.includes(roomId) && g.actions.includes('view') && g.actions.includes(action) && Date.parse(g.expiresAt) > now)
}
export function syncTeachingScopes(state, now = Date.now()) {
  state.grants = state.grants.filter(g => g.source !== '任教同步')
  for (const teacher of state.teachers) if (teacher.roomIds.length) state.grants.push({ id: id(), teacherId: teacher.id, roomIds: [...teacher.roomIds], actions: ['view'], expiresAt: new Date(now + 30 * 86400000).toISOString(), source: '任教同步' })
  auditAccess(state, '同步任教范围', '仅同步查看画面权限，有效期 30 天；控制和喊话需单独审批')
}
export function startRemoteSession(state, room, kind, minutes = 10, now = Date.now()) {
  if (!room?.online) return { error: '设备离线，不能开始演示会话' }
  if (!['control', 'talk'].includes(kind) || !Number.isInteger(minutes) || minutes < 1 || minutes > 30) return { error: '会话类型或有效期无效' }
  if (state.remoteSessions.some(s => s.roomId === room.id && s.status === 'active' && s.expiresAt > now)) return { error: '该教室已有会话，请先结束或等待到期' }
  const session = { id: id(), roomId: room.id, roomName: room.name || room.sn, kind, status: 'active', at: now, expiresAt: now + minutes * 60000, endedAt: null, events: [{ at: now, action: '会话开始', detail: '仅本地交互演示' }] }
  state.remoteSessions.unshift(session)
  if (state.remoteSessions.length > 100) { const removable = state.remoteSessions.findLastIndex(s => s.status !== 'active' || s.expiresAt <= now); if (removable >= 0) state.remoteSessions.splice(removable, 1) }
  return { session }
}
export function sessionEvent(session, action, detail, now = Date.now()) {
  if (session.status !== 'active') return '会话已结束'
  if (session.expiresAt <= now) { endRemoteSession(session, 'expired', now); return '会话已到期' }
  session.events.push({ at: now, action, detail: String(detail).slice(0, 200) }); if (session.events.length > 200) session.events.splice(1, 1)
  return ''
}
export function endRemoteSession(session, status = 'ended', now = Date.now()) {
  if (session.status !== 'active') return false
  session.status = status; session.endedAt = now; session.events.push({ at: now, action: status === 'expired' ? '会话到期' : '会话结束', detail: '未发送真实设备控制事件' }); return true
}
export function releaseTeachingMedia(state) { state.mediaFiles.forEach(f => { if (f.url) URL.revokeObjectURL(f.url) }); state.mediaFiles = [] }
