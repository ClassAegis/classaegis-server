import { mkdir, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { createTimetableState } from '../src/utils/timetable.js'
import { demoRooms } from '../src/utils/patrol.js'
import { writeTimetableWorkbook } from '../src/utils/teaching-workbook.js'
const folder = new URL('../docs/fixtures/', import.meta.url)
await mkdir(folder, { recursive:true })
const plan = createTimetableState(true,demoRooms).plans[0]
plan.lessons = [{ roomId:demoRooms[0].id, day:1, periodId:'period-1', subject:'Excel导入示例', teacher:'示例教师' }]
const target = new URL('teaching-timetable.xlsx',folder)
await writeFile(target,Buffer.from(await writeTimetableWorkbook(plan,demoRooms)))
console.log(`已生成 ${fileURLToPath(target)}（真实 XLSX，1 条课程）`)
