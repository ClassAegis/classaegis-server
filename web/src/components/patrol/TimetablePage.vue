<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, ArrowLeft, Download, Upload, Clock } from '@element-plus/icons-vue'
import { activateTimetable, clonePlan, defaultPeriods, lessonKey, mergeLessons, parseTimetableCsv, timetableCsv, validateTimetable, validatePlanLessons, timetableProfiles, roomProfile, weekdays } from '../../utils/timetable.js'
import { writeTimetableWorkbook, readTimetableWorkbook } from '../../utils/teaching-workbook.js'
import { downloadFile } from '../../utils/patrol.js'

const props = defineProps({ state: { type: Object, required: true }, rooms: { type: Array, default: () => [] }, demoMode: Boolean, canWrite: Boolean })
const emit = defineEmits(['open-patrol'])
const writable = computed(() => props.demoMode && props.canWrite)
const query = ref(''), status = ref('all'), selectedId = ref(''), selectedRoom = ref(props.rooms[0]?.id || '')
const selected = computed(() => props.state.plans.find(row => row.id === selectedId.value))
const activePlan = computed(() => props.state.plans.find(row => row.enabled))
const classPeriods = computed(() => selected.value ? roomProfile(selected.value, selectedRoom.value).periods : [])
function assignProfile(profileId) {
  if (!writable.value || !selected.value) return
  const candidate = { ...clonePlan(selected.value), roomProfiles: { ...selected.value.roomProfiles, [selectedRoom.value]: profileId } }
  const error = validateTimetable(candidate, props.rooms)
  if (error) return ElMessage.warning(error)
  selected.value.roomProfiles = candidate.roomProfiles
  ElMessage.success('已更新本班作息，点播按实际时间匹配')
}
const filtered = computed(() => props.state.plans.filter(row => row.name.toLowerCase().includes(query.value.trim().toLowerCase()) && (status.value === 'all' || row.enabled === (status.value === 'enabled'))))
const coveredRooms = plan => new Set(plan.lessons.map(row => row.roomId)).size
const metaOpen = ref(false), metaError = ref(''), meta = reactive({ id: '', name: '', startDate: '', endDate: '' })
function editMeta(plan) {
  if (!writable.value) return
  Object.assign(meta, plan ? { id: plan.id, name: plan.name, startDate: plan.startDate, endDate: plan.endDate } : { id: '', name: '', startDate: '2026-09-01', endDate: '2027-01-31' })
  metaError.value = ''; metaOpen.value = true
}
function saveMeta() {
  if (!writable.value) return
  const original = props.state.plans.find(row => row.id === meta.id)
  const value = { ...(original ? clonePlan(original) : { periods: defaultPeriods(), lessons: [], enabled: false }), ...meta, name: meta.name.trim() }
  metaError.value = validateTimetable(value, props.rooms, original)
  if (metaError.value) return
  if (original) Object.assign(original, value)
  else { value.id = crypto.randomUUID(); props.state.plans.push(value); selectedId.value = value.id }
  metaOpen.value = false; ElMessage.success('已保存演示排课计划')
}
async function toggle(plan) {
  if (!writable.value) return
  if (plan.enabled) { plan.enabled = false; return }
  if (activePlan.value) {
    try { await ElMessageBox.confirm(`启用“${plan.name}”将停用“${activePlan.value.name}”。是否切换？`, '切换排课计划', { confirmButtonText: '切换并启用', cancelButtonText: '取消' }) } catch { return }
  }
  const error = activateTimetable(props.state, plan.id, props.rooms)
  if (error) ElMessage.error(error)
  else ElMessage.success('已启用演示课表，点播巡视将使用此计划')
}
function copy(plan) {
  if (!writable.value) return
  props.state.plans.push({ ...clonePlan(plan), id: crypto.randomUUID(), name: (plan.name.slice(0, 35) + ' · 副本'), enabled: false })
  ElMessage.success('已复制为未启用计划')
}
async function remove(plan) {
  if (!writable.value || plan.enabled) return
  try { await ElMessageBox.confirm(`删除演示计划“${plan.name}”及其课表？`, '删除排课计划', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }); props.state.plans = props.state.plans.filter(row => row.id !== plan.id) } catch { /* 取消 */ }
}
const lessonOpen = ref(false), lessonError = ref(''), lesson = reactive({ roomId: '', day: 1, periodId: '', subject: '', teacher: '' })
function cell(day, periodId) { return selected.value?.lessons.find(row => row.roomId === selectedRoom.value && row.day === day && row.periodId === periodId) }
function editLesson(day, periodId) {
  if (!writable.value || !selectedRoom.value) return
  Object.assign(lesson, cell(day, periodId) || { roomId: selectedRoom.value, day, periodId, subject: '', teacher: '' })
  lessonError.value = ''; lessonOpen.value = true
}
function saveLesson(clear = false) {
  if (!writable.value || !selected.value) return
  const remaining = selected.value.lessons.filter(row => lessonKey(row) !== lessonKey(lesson))
  const result = clear ? remaining : [...remaining, { ...lesson, subject: lesson.subject.trim(), teacher: lesson.teacher.trim() }]
  lessonError.value = validatePlanLessons({ ...selected.value, lessons: result }, props.rooms)
  if (lessonError.value) return
  selected.value.lessons = result; lessonOpen.value = false
  ElMessage.success(clear ? '已清空此课节' : '已保存演示课程')
}
const periodsOpen = ref(false), periodsError = ref(''), profilesDraft = ref([]), profileId = ref('')
const periodDraft = computed(() => profilesDraft.value.find(p => p.id === profileId.value)?.periods || [])
function editPeriods() { if (!writable.value || !selected.value) return; profilesDraft.value = clonePlan(timetableProfiles(selected.value)); profileId.value = roomProfile(selected.value,selectedRoom.value).id; periodsError.value = ''; periodsOpen.value = true }
function addProfile() { if (profilesDraft.value.length >= 8) return; const value = { id: crypto.randomUUID(), name: `新作息 ${profilesDraft.value.length + 1}`, periods: clonePlan(periodDraft.value) }; profilesDraft.value.push(value); profileId.value = value.id }
function removeProfile() { if (profilesDraft.value[0]?.id === profileId.value || Object.values(selected.value.roomProfiles || {}).includes(profileId.value)) return ElMessage.warning('默认作息或已关联教室的作息不能删除'); profilesDraft.value = profilesDraft.value.filter(p => p.id !== profileId.value); profileId.value = profilesDraft.value[0].id }
function addPeriod() { periodDraft.value.push({ id: crypto.randomUUID(), name: `第 ${periodDraft.value.length + 1} 节`, start: '', end: '' }) }
function savePeriods() {
  if (!writable.value || !selected.value) return
  const profiles = clonePlan(profilesDraft.value)
  const next = { ...clonePlan(selected.value), profiles, periods: profiles[0].periods }
  periodsError.value = validateTimetable(next, props.rooms)
  if (periodsError.value) return
  selected.value.profiles = next.profiles; selected.value.periods = next.periods; periodsOpen.value = false; ElMessage.success('已保存多套作息，点播巡视同步更新')
}
const importOpen = ref(false), importScope = ref(''), importRows = ref([]), importErrors = ref([]), importing = ref(false), fileName = ref(''), fileInput = ref(null)
const importPlanId = ref('')
let importVersion = 0
const replacements = computed(() => importRows.value.filter(row => selected.value?.lessons.some(existing => lessonKey(existing) === lessonKey(row))).length)
function openImport(roomId) {
  if (!writable.value || !selected.value) return
  importVersion++; importing.value = false
  importScope.value = roomId; importPlanId.value = selected.value.id; importRows.value = []; importErrors.value = []; fileName.value = ''; importOpen.value = true
}
async function template() {
  if (!selected.value) return
  try { downloadFile('classaegis-timetable-template.xlsx', await writeTimetableWorkbook(selected.value,props.rooms,{ template:true,roomId:importScope.value }), 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet') }
  catch(e) { ElMessage.error('模板生成失败：' + e.message) }
}
async function exportExcel() {
  if (!selected.value) return
  try { downloadFile('classaegis-timetable.xlsx', await writeTimetableWorkbook(selected.value,props.rooms,{ roomId:selectedRoom.value }), 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet') }
  catch(e) { ElMessage.error('导出失败：' + e.message) }
}
async function readFile(event) {
  const file = event.target.files?.[0]; event.target.value = ''
  if (!file || !writable.value || !selected.value) return
  const id = importPlanId.value
  const version = ++importVersion
  fileName.value = file.name; importRows.value = []; importErrors.value = []; importing.value = true
  try {
    if (file.size > 2 * 1024 * 1024) { importErrors.value = ['文件不能超过 2 MB']; return }
    const isExcel = /\.xlsx$/i.test(file.name)
    const content = isExcel ? await file.arrayBuffer() : await file.text()
    if (version !== importVersion || !importOpen.value || id !== selected.value?.id) return
    const result = isExcel ? await readTimetableWorkbook(content, selected.value, props.rooms, importScope.value) : parseTimetableCsv(content, selected.value, props.rooms, importScope.value)
    if (version !== importVersion || !importOpen.value || id !== selected.value?.id) return
    importRows.value = result.rows; importErrors.value = result.errors
  } catch { if (version === importVersion) importErrors.value = ['无法读取文件，请使用有效的 Excel 或 UTF-8 CSV'] }
  finally { if (version === importVersion) importing.value = false }
}
function confirmImport() {
  if (!writable.value || importing.value || importErrors.value.length || !importRows.value.length || selected.value?.id !== importPlanId.value) return
  const next = mergeLessons(selected.value.lessons, importRows.value)
  const error = validatePlanLessons({ ...selected.value, lessons: next }, props.rooms)
  if (error) { importErrors.value = [error]; return }
  selected.value.lessons = next; importOpen.value = false; ElMessage.success('课表已整批导入演示会话')
}
function exportCsv() { if (props.demoMode && selected.value) downloadFile('classaegis-timetable.csv', timetableCsv(selected.value, props.rooms, selectedRoom.value), 'text/csv;charset=utf-8') }
</script>

<template>
  <div class="timetable-page patrol-v2">
    <div class="page-heading"><div><h1>排课管理</h1><p>维护学期计划与班级课表，为点播巡视提供课程信息。</p></div><el-button v-if="!selected" type="primary" :disabled="!writable" @click="editMeta()"><el-icon><Plus /></el-icon>创建排课计划</el-button><el-button v-else @click="selectedId = ''"><el-icon><ArrowLeft /></el-icon>返回计划列表</el-button></div>
    <div class="patrol-mode-notice"><span class="patrol-demo-dot"></span>{{ demoMode ? '前端演示 · 已保存课表在本次会话内跨页保留，刷新或退出登录后重置。' : '排课服务尚未接入，当前不提供真实课表编辑和启用操作。' }}</div>
    <template v-if="!selected">
      <div class="timetable-active"><span><i :class="{ enabled: activePlan }"></i>{{ activePlan ? '当前启用' : '暂无启用计划' }}<strong v-if="activePlan">{{ activePlan.name }}</strong><small>全校同时使用一份排课计划</small></span><el-button text type="primary" :disabled="!activePlan" @click="emit('open-patrol')">前往点播巡视 →</el-button></div>
      <section class="timetable-panel"><div class="timetable-toolbar"><el-input v-model="query" clearable placeholder="搜索计划名称" aria-label="搜索排课计划"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-select v-model="status" aria-label="排课计划状态"><el-option label="全部状态" value="all" /><el-option label="已启用" value="enabled" /><el-option label="未启用" value="disabled" /></el-select><small>共 {{ filtered.length }} 个计划</small></div>
        <div class="patrol-table-scroll"><el-table :data="filtered" class="timetable-plan-table"><el-table-column label="计划名称" min-width="200"><template #default="{ row }"><strong class="timetable-plan-name">{{ row.name }}</strong><small class="timetable-secondary">{{ coveredRooms(row) }} 间教室 · {{ row.lessons.length }} 节课程 / 周</small></template></el-table-column><el-table-column label="生效日期" min-width="205"><template #default="{ row }">{{ row.startDate }} — {{ row.endDate }}</template></el-table-column><el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'" effect="plain" size="small">{{ row.enabled ? '已启用' : '未启用' }}</el-tag></template></el-table-column><el-table-column label="操作" min-width="310"><template #default="{ row }"><el-button text type="primary" @click="selectedId = row.id">课表设置</el-button><el-button text type="primary" :disabled="!writable" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</el-button><el-button text :disabled="!writable" @click="editMeta(row)">编辑</el-button><el-button text :disabled="!writable" @click="copy(row)">复制</el-button><el-button text type="danger" :disabled="!writable || row.enabled" :title="row.enabled ? '请先停用计划' : ''" @click="remove(row)">删除</el-button></template></el-table-column><template #empty><el-empty :description="demoMode ? '暂无匹配的排课计划' : '排课服务尚未接入'" /></template></el-table></div>
      </section><p class="timetable-footnote">创建计划 → 设置课节时间 → 录入或导入班级课表 → 启用计划。开始日期创建后不可修改。</p>
    </template>
    <template v-else>
      <div class="timetable-plan-bar"><div><strong>{{ selected.name }}</strong><el-tag :type="selected.enabled ? 'success' : 'info'" size="small" effect="plain">{{ selected.enabled ? '已启用' : '未启用' }}</el-tag><small>{{ selected.startDate }} — {{ selected.endDate }}</small></div><el-button :disabled="!writable" @click="editPeriods"><el-icon><Clock /></el-icon>多套作息管理</el-button></div>
      <div class="timetable-workspace"><aside class="timetable-directory"><h2>班级课表 <small>{{ rooms.length }}</small></h2><button v-for="room in rooms" :key="room.id" :class="{ active: selectedRoom === room.id }" @click="selectedRoom = room.id"><span>{{ room.name || room.sn }}</span><small>{{ selected.lessons.filter(row => row.roomId === room.id).length || '—' }}</small></button></aside>
        <section class="timetable-panel timetable-grid-panel"><div class="timetable-grid-heading"><div><h2>{{ rooms.find(row => row.id === selectedRoom)?.name || '选择教室' }}</h2><p>每周重复课表 · 点击课节编辑，按本班作息参与点播</p></div><div class="timetable-actions"><el-button :disabled="!selectedRoom || !demoMode" @click="exportCsv"><el-icon><Download /></el-icon>导出本班</el-button><el-button :disabled="!writable || !selectedRoom" @click="openImport(selectedRoom)"><el-icon><Upload /></el-icon>导入本班</el-button><el-button type="primary" plain :disabled="!writable" @click="openImport('')">导入全校课表</el-button></div></div>
          <div class="teaching-toolbar compact"><span>本班作息</span><el-select :model-value="roomProfile(selected,selectedRoom).id" :disabled="!writable" aria-label="本班作息" @update:model-value="assignProfile"><el-option v-for="p in timetableProfiles(selected)" :key="p.id" :value="p.id" :label="p.name"/></el-select><small>{{ timetableProfiles(selected).length }} 套作息 · 变更会检查实际时段冲突</small><el-button @click="exportExcel">导出 Excel</el-button></div><div class="timetable-grid-scroll"><table class="timetable-grid"><thead><tr><th scope="col">课节 / 时间</th><th v-for="day in weekdays" :key="day" scope="col">{{ day }}</th></tr></thead><tbody><tr v-for="period in classPeriods" :key="period.id"><th scope="row">{{ period.name }}<small>{{ period.start }}—{{ period.end }}</small></th><td v-for="(day, index) in weekdays" :key="day"><button class="timetable-cell" :class="{ filled: cell(index + 1, period.id) }" :disabled="!writable || !selectedRoom" :aria-label="`${day}${period.name}课程`" @click="editLesson(index + 1, period.id)"><template v-if="cell(index + 1, period.id)"><strong>{{ cell(index + 1, period.id).subject }}</strong><small>{{ cell(index + 1, period.id).teacher || '未填写授课人' }}</small></template><span v-else>＋</span></button></td></tr></tbody></table></div><p class="timetable-footnote">同一授课人的实际授课时间不能重叠，支持跨作息检查。课间点播自动定位下一课节；未排课的教室不会出现在点播结果中。</p>
        </section></div>
    </template>
  </div>
  <el-dialog v-model="metaOpen" :title="meta.id ? '编辑排课计划' : '创建排课计划'" width="510px" class="patrol-form-dialog" destroy-on-close><el-form label-position="top" @submit.prevent="saveMeta"><el-form-item label="计划名称" required><el-input v-model="meta.name" maxlength="40" placeholder="例如：2026 秋季学期" aria-label="排课计划名称" /></el-form-item><div class="timetable-meta-dates"><el-form-item label="开始日期" required><el-input v-model="meta.startDate" type="date" :disabled="!!meta.id" aria-label="学期开始日期" /></el-form-item><el-form-item label="结束日期" required><el-input v-model="meta.endDate" type="date" aria-label="学期结束日期" /></el-form-item></div><p class="inspection-hint">创建后开始日期不可修改。新计划默认未启用。</p><el-alert v-if="metaError" :title="metaError" type="error" :closable="false" /></el-form><template #footer><el-button @click="metaOpen = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="saveMeta">保存计划</el-button></template></el-dialog>
  <el-dialog v-model="lessonOpen" title="编辑课程" width="440px" class="patrol-form-dialog" destroy-on-close><p class="timetable-footnote">{{ weekdays[lesson.day - 1] }} · {{ classPeriods.find(row => row.id === lesson.periodId)?.name }}</p><el-form label-position="top" @submit.prevent="saveLesson()"><el-form-item label="科目" required><el-input v-model="lesson.subject" maxlength="30" aria-label="课程科目" placeholder="例如：语文" /></el-form-item><el-form-item label="授课人"><el-input v-model="lesson.teacher" maxlength="40" aria-label="课程授课人" placeholder="未填写时仅显示科目" /></el-form-item><el-alert v-if="lessonError" :title="lessonError" type="error" :closable="false" /></el-form><template #footer><el-button type="danger" text :disabled="!writable" @click="saveLesson(true)">清空此课节</el-button><el-button @click="lessonOpen = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="saveLesson()">保存课程</el-button></template></el-dialog>
  <el-dialog v-model="periodsOpen" title="课节时间设置" width="650px" class="patrol-form-dialog" destroy-on-close><p class="timetable-footnote">每个计划最多 8 套作息，每套最多 12 节。保存后可在班级课表选择本班作息。</p><div class="teaching-toolbar compact"><el-select v-model="profileId" aria-label="编辑作息方案"><el-option v-for="p in profilesDraft" :key="p.id" :value="p.id" :label="p.name"/></el-select><el-button :disabled="profilesDraft.length >= 8" @click="addProfile">复制为新作息</el-button><el-button type="danger" text @click="removeProfile">删除此作息</el-button></div><el-input v-if="profilesDraft.find(p => p.id === profileId)" v-model="profilesDraft.find(p => p.id === profileId).name" maxlength="30" aria-label="作息名称"/><div class="timetable-periods"><div v-for="(period, index) in periodDraft" :key="period.id" class="timetable-period-row"><el-input v-model="period.name" maxlength="20" :aria-label="`课节${index + 1}名称`" /><el-input v-model="period.start" type="time" :aria-label="`课节${index + 1}开始`" /><span>至</span><el-input v-model="period.end" type="time" :aria-label="`课节${index + 1}结束`" /><el-button text type="danger" :disabled="!writable || selected?.lessons.some(row => row.periodId === period.id && roomProfile(selected,row.roomId).id === profileId)" @click="periodDraft.splice(index, 1)">移除</el-button></div></div><el-button text type="primary" :disabled="!writable || periodDraft.length >= 12" @click="addPeriod">＋ 添加课节</el-button><el-alert v-if="periodsError" :title="periodsError" type="error" :closable="false" /><template #footer><el-button @click="periodsOpen = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="savePeriods">保存课节时间</el-button></template></el-dialog>
  <el-dialog v-model="importOpen" :title="importScope ? '导入本班课表' : '导入全校课表'" width="730px" class="patrol-form-dialog" destroy-on-close :close-on-click-modal="false"><p class="timetable-footnote">下载 Excel 模板后填写，也支持原有 UTF-8 CSV。先设置作息与教室关联。相同教室、星期、课节的课程会被覆盖，其余课程保留；任何错误都会阻止整批导入。</p><div class="timetable-import-tools"><el-button @click="template">下载课表模板</el-button><el-button type="primary" plain :loading="importing" :disabled="!writable || importing" @click="fileInput?.click()">选择 Excel / CSV</el-button><input ref="fileInput" hidden type="file" accept=".xlsx,.csv" aria-label="上传课表文件" @change="readFile" /><small>{{ fileName || 'Excel 2 MB / CSV 1 MB / 2000 条' }}</small></div><ul v-if="importErrors.length" class="patrol-import-errors"><li v-for="error in importErrors" :key="error">{{ error }}</li></ul><p v-if="fileName" class="timetable-footnote">有效 {{ importRows.length }} 条 · 覆盖 {{ replacements }} 条{{ importErrors.length ? ' · 存在错误，不能导入' : '' }}</p><div class="patrol-table-scroll"><el-table :data="importRows.slice(0, 50)" max-height="300"><el-table-column label="教室" min-width="130"><template #default="{ row }">{{ rooms.find(room => room.id === row.roomId)?.name }}</template></el-table-column><el-table-column label="星期" width="75"><template #default="{ row }">{{ weekdays[row.day - 1] }}</template></el-table-column><el-table-column label="课节" width="85"><template #default="{ row }">{{ selected ? roomProfile(selected,row.roomId).periods.find(period => period.id === row.periodId)?.name : '' }}</template></el-table-column><el-table-column prop="subject" label="科目" min-width="90" /><el-table-column prop="teacher" label="授课人" min-width="100" /></el-table></div><p v-if="importRows.length > 50" class="inspection-hint">预览前 50 条，确认时导入全部有效记录。</p><template #footer><el-button @click="importOpen = false">取消</el-button><el-button type="primary" :disabled="!writable || importing || !importRows.length || !!importErrors.length" @click="confirmImport">确认导入 {{ importRows.length }} 条</el-button></template></el-dialog>
</template>
