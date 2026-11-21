import { weekdays, timetableHeader, roomProfile, mergeLessons, validatePlanLessons } from './timetable.js'
async function excel() { const module = await import('exceljs'); return module.default || module }
export async function writeTimetableWorkbook(plan, rooms, { template = false, roomId = '' } = {}) {
  const ExcelJS = await excel(), workbook = new ExcelJS.Workbook()
  workbook.creator = 'ClassAegis'
  const sheet = workbook.addWorksheet('课表')
  sheet.addRow(timetableHeader)
  const lessons = template ? [] : plan.lessons.filter(r => !roomId || r.roomId === roomId)
  for (const row of lessons) sheet.addRow([rooms.find(r => r.id === row.roomId)?.name || '', weekdays[row.day - 1], roomProfile(plan,row.roomId).periods.find(p => p.id === row.periodId)?.name || '', row.subject, row.teacher])
  sheet.columns.forEach(c => { c.width = 24 }); sheet.getRow(1).font = { bold: true }; sheet.views = [{ state:'frozen',ySplit:1 }]
  const guide = workbook.addWorksheet('填写说明'); guide.addRows([['请勿修改课表的标题行，填写文本，勿使用公式。'],['同一教室、星期、课节将覆盖原课程；其他课程保留。'],['请先在页面维护作息与教室关联，再按下表课节名称填写。'],['教室','作息','课节','开始','结束'],...rooms.filter(r => !roomId || r.id === roomId).flatMap(r => roomProfile(plan,r.id).periods.map(p => [r.name,roomProfile(plan,r.id).name,p.name,p.start,p.end]))]); guide.columns.forEach(c => { c.width = 25 })
  return workbook.xlsx.writeBuffer()
}
export async function readTimetableWorkbook(buffer, plan, rooms, roomId = '') {
  if (buffer.byteLength > 2 * 1024 * 1024) return { rows:[],errors:['Excel 文件不能超过 2 MB'] }
  const ExcelJS = await excel(), workbook = new ExcelJS.Workbook()
  await workbook.xlsx.load(buffer)
  const sheet = workbook.getWorksheet('课表'), rows = [], errors = []
  if (!sheet || sheet.rowCount < 2 || sheet.rowCount > 2001) return { rows,errors:['工作簿需包含“课表”工作表和 1—2000 条课程'] }
  if (!timetableHeader.every((h,i) => sheet.getRow(1).getCell(i+1).value === h)) return { rows,errors:['标题行不符合课表模板'] }
  for (let i=2;i<=sheet.rowCount;i++) {
    const record = sheet.getRow(i), cells = Array.from({length:5},(_,c) => record.getCell(c+1).value)
    if (cells.every(c => c === null || c === '')) continue
    if (record.cellCount > 5 && record.values.slice(6).some(c => c != null)) { errors.push(`第 ${i} 行：只允许五列`); continue }
    if (cells.some(c => c !== null && !['string','number'].includes(typeof c))) { errors.push(`第 ${i} 行：不允许公式、超链接或富文本，请粘贴为纯文本`); continue }
    const [name,day,periodName,subject,teacher] = cells.map(c => String(c ?? '').trim())
    const matches = rooms.filter(r => (r.name || r.sn) === name), room = matches[0]
    const period = roomProfile(plan,room?.id).periods.find(p => p.name === periodName)
    const row = { roomId:matches.length === 1 ? room.id : '',day:weekdays.indexOf(day)+1,periodId:period?.id || '',subject,teacher }
    const error = roomId && roomId !== row.roomId ? '本班导入不能包含其他教室' : validatePlanLessons({ ...plan,lessons:[...rows,row] },rooms)
    if (error) errors.push(`第 ${i} 行：${error}`); else rows.push(row)
  }
  if (!rows.length && !errors.length) errors.push('没有可导入课程')
  const error = errors.length ? '' : validatePlanLessons({ ...plan,lessons:mergeLessons(plan.lessons,rows) },rooms)
  if (error) errors.push(error)
  return { rows,errors }
}
