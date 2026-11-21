<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Download, Upload } from '@element-plus/icons-vue'
import { defaultPeriods, weekdays } from '../../utils/timetable.js'
import { useOperations, saveDownload } from './useOperations.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean })
const plans = ref([]), places = ref([]), query = ref(''), editorOpen = ref(false), editorTab = ref('info'), profileId = ref(''), lessonPage = ref(1), lessonRoom = ref(''), lessonOpen = ref(false), lessonIndex = ref(-1), importOpen = ref(false), importPreview = ref(null), fileInput = ref(null), importBusy = ref(false), currentOpen = ref(false), currentLessons = ref([]), baseline = ref('')
const form = reactive({ profiles: [], lessons: [], roomProfiles: {} }), lesson = reactive({})
const clone = value => JSON.parse(JSON.stringify(value))
const rooms = computed(() => places.value.filter(row => row.kind === 'ROOM'))
const active = computed(() => plans.value.find(row => row.enabled))
const visible = computed(() => plans.value.filter(row => row.name.includes(query.value.trim())))
const selectedProfile = computed(() => form.profiles.find(row => row.id === profileId.value))
const dirty = computed(() => JSON.stringify(form) !== baseline.value)
const boundRooms = computed(() => rooms.value.filter(row => form.roomProfiles[row.id]))
const filteredLessons = computed(() => form.lessons.map((row,index) => ({ ...row, index })).filter(row => !lessonRoom.value || row.roomId === lessonRoom.value))
const pagedLessons = computed(() => filteredLessons.value.slice((lessonPage.value - 1) * 20, lessonPage.value * 20))
const lessonPeriods = computed(() => form.profiles.find(row => row.id === form.roomProfiles[lesson.roomId])?.periods || [])
const roomName = id => places.value.find(row => row.id === id)?.name || id
const roomPath = id => { const p = places.value.find(row => row.id === id); return p ? [p.parentId ? roomPath(p.parentId) : '',p.name].filter(Boolean).join(' / ') : '' }
const periodName = row => form.profiles.find(p => p.id === form.roomProfiles[row.roomId])?.periods.find(p => p.id === row.periodId)?.name || '课节已移除'
const { request, refresh, mutate, loading, busy, error, writable } = useOperations(props, async () => { const [p, r] = await Promise.all([request('/timetables'), request('/places')]); plans.value = p; places.value = r })
defineExpose({ refresh })
async function edit(row, copy = false) {
  if (row) { try { row = await request(`/timetables/${row.id}`) } catch(e) { error.value = e.message; return } }
  Object.keys(form).forEach(key => delete form[key])
  Object.assign(form, row ? clone(row) : { id: '', name: '', startDate: '2026-09-01', endDate: '2027-01-31', zone: 'Asia/Shanghai', revision: 0, enabled: false, profiles: [{ id: crypto.randomUUID(), name: '常规作息', periods: defaultPeriods() }], roomProfiles: {}, lessons: [] })
  if (copy) { form.id = ''; form.name = form.name.slice(0,70) + ' · 副本'; form.revision = 0; form.enabled = false }
  baseline.value = JSON.stringify(form); editorTab.value = 'info'; profileId.value = form.profiles[0]?.id || ''; lessonPage.value = 1; lessonRoom.value = ''; editorOpen.value = true
}
function acceptSaved(saved) { Object.keys(form).forEach(key => delete form[key]); Object.assign(form,saved); baseline.value = JSON.stringify(form) }
async function save() { await mutate(async () => { const saved = await request(`/timetables${form.id ? '/' + form.id : ''}`, form.id ? 'PUT' : 'POST', form); acceptSaved(saved) }, '课表已持久化保存') }
async function toggle(row) {
  if (!row.enabled) { try { await ElMessageBox.confirm(`启用“${row.name}”${active.value ? `，同时停用“${active.value.name}”` : ''}？`, '切换全校课表') } catch { return } }
  await mutate(() => request(`/timetables/${row.id}/enable`, 'POST', { revision: row.revision, enabled: !row.enabled }), row.enabled ? '课表已停用' : '课表已启用')
}
async function remove(row) { try { await ElMessageBox.confirm(`删除“${row.name}”及其课表？`, '删除未启用计划', { type: 'warning' }) } catch { return } await mutate(() => request(`/timetables/${row.id}?revision=${row.revision}`, 'DELETE'), '计划已删除') }
function addProfile(copy = false) { const id = crypto.randomUUID(); form.profiles.push({ id, name: copy ? `${selectedProfile.value.name}副本` : `作息${form.profiles.length + 1}`, periods: copy ? clone(selectedProfile.value.periods) : defaultPeriods() }); profileId.value = id }
function removeProfile() {
  if (form.profiles.length < 2) return ElMessage.warning('至少保留一套作息')
  if (Object.values(form.roomProfiles).includes(profileId.value)) return ElMessage.warning('先将使用此作息的教室改为其他作息')
  form.profiles = form.profiles.filter(row => row.id !== profileId.value); profileId.value = form.profiles[0].id
}
function bind(room, value) { if (value) form.roomProfiles[room] = value; else delete form.roomProfiles[room] }
function addPeriod() { selectedProfile.value.periods.push({ id: crypto.randomUUID(), name: `第${selectedProfile.value.periods.length + 1}节`, start: '', end: '' }) }
function editLesson(row) {
  lessonIndex.value = row?.index ?? -1
  Object.assign(lesson, row ? clone(row) : { roomId: lessonRoom.value || boundRooms.value[0]?.id || '', day: 1, periodId: '', subject: '', teacher: '' })
  if (!row) lesson.periodId = lessonPeriods.value[0]?.id || ''; lessonOpen.value = true
}
function saveLesson() {
  if (!lesson.roomId || !lesson.periodId || !lesson.subject.trim()) return ElMessage.warning('请选择教室、课节并填写科目')
  const value = { roomId: lesson.roomId, day: lesson.day, periodId: lesson.periodId, subject: lesson.subject.trim(), teacher: lesson.teacher.trim() }
  if (lessonIndex.value < 0) form.lessons.push(value); else form.lessons[lessonIndex.value] = value
  lessonOpen.value = false
}
async function workbook(template) {
  try { const file = await request(`/timetables/${form.id}/workbook?template=${template}`); saveDownload(file.filename, Uint8Array.from(atob(file.base64), c => c.charCodeAt(0)), 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet') }
  catch(e) { error.value = e.message }
}
async function importFile(event) {
  const file = event.target.files?.[0]; event.target.value = ''; if (!file || !form.id || dirty.value || importBusy.value) return
  importBusy.value = true; importPreview.value = null
  try {
    if (!file.name.toLowerCase().endsWith('.xlsx') || file.size > 768 * 1024) throw new Error('仅接受768KiB以内的xlsx，请使用模板')
    const bytes = new Uint8Array(await file.arrayBuffer()); let binary = ''; for (const byte of bytes) binary += String.fromCharCode(byte)
    importPreview.value = await request(`/timetables/${form.id}/import-preview`, 'POST', { revision: form.revision, base64: btoa(binary) }); importOpen.value = true
  } catch(e) { error.value = e.message; ElMessage.error(e.message) }
  finally { importBusy.value = false }
}
async function confirmImport() {
  if (!importPreview.value || importPreview.value.errors.length || dirty.value || form.revision !== importPreview.value.revision) return
  if (await mutate(async () => { const saved = await request(`/timetables/${form.id}`, 'PUT', { ...form, lessons: importPreview.value.mergedLessons }); acceptSaved(saved) }, '课程已整批导入并保存')) importOpen.value = false
}
async function closeEditor(done) { if (busy.value || importBusy.value) return; if (dirty.value) { try { await ElMessageBox.confirm('放弃未保存的课表修改？', '关闭编辑') } catch { return } } done() }
async function current() { try { currentLessons.value = (await request('/timetables/resolve')).items; currentOpen.value = true } catch(e) { error.value = e.message } }
</script>

<template>
  <div class="ops-page"><header class="page-heading"><div><h1>排课管理</h1><p>持久化学期课表，支持多作息、班级关联和Excel导入。</p></div><div class="ops-inline"><el-button :loading="loading" @click="refresh"><el-icon><Refresh /></el-icon>刷新</el-button><el-button @click="current">当前 / 下节课程</el-button><el-button type="primary" :disabled="!writable" @click="edit()"><el-icon><Plus /></el-icon>创建计划</el-button></div></header><el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section class="ops-panel"><div class="ops-toolbar"><el-input v-model="query" placeholder="搜索学期计划" clearable /><span class="ops-spacer"></span><p>当前启用：{{ active?.name || '暂无' }} · 全校同时仅启用一份</p></div><el-table v-loading="loading" :data="visible" empty-text="暂无学期计划"><el-table-column label="计划名称" min-width="210"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ row.profileCount }}套作息 · {{ row.roomCount }}间教室 · {{ row.lessonCount }}节课程</small></template></el-table-column><el-table-column label="生效日期" min-width="220"><template #default="{ row }">{{ String(row.startDate).slice(0,10) }} — {{ String(row.endDate).slice(0,10) }}</template></el-table-column><el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'" size="small">{{ row.enabled ? '已启用' : '未启用' }}</el-tag></template></el-table-column><el-table-column label="操作" min-width="290"><template #default="{ row }"><el-button link type="primary" @click="edit(row)">{{ writable ? '编辑课表' : '查看课表' }}</el-button><el-button link :disabled="!writable || busy" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</el-button><el-button link :disabled="!writable" @click="edit(row, true)">复制</el-button><el-button link type="danger" :disabled="!writable || row.enabled || busy" @click="remove(row)">删除</el-button></template></el-table-column></el-table></section>
    <el-dialog v-model="editorOpen" :title="form.id ? form.name : '创建排课计划'" width="1080px" :close-on-click-modal="false" :before-close="closeEditor">
      <el-alert v-if="error" :title="error" type="error" :closable="false" /><el-tabs v-model="editorTab"><el-tab-pane label="学期信息" name="info" /><el-tab-pane label="作息时间" name="profiles" /><el-tab-pane label="教室关联" name="rooms" /><el-tab-pane :label="`课程表 · ${form.lessons.length}`" name="lessons" /></el-tabs>
      <el-form v-if="editorTab === 'info'" label-position="top" :disabled="!writable || busy"><div class="ops-form-grid"><el-form-item label="学期名称"><el-input v-model="form.name" maxlength="80" /></el-form-item><el-form-item label="校园时区"><el-select v-model="form.zone" filterable allow-create><el-option label="Asia/Shanghai" value="Asia/Shanghai" /><el-option label="UTC" value="UTC" /></el-select></el-form-item><el-form-item label="开始日期（创建后不可改）"><el-date-picker v-model="form.startDate" value-format="YYYY-MM-DD" :disabled="!!form.id" /></el-form-item><el-form-item label="结束日期"><el-date-picker v-model="form.endDate" value-format="YYYY-MM-DD" /></el-form-item></div><p class="ops-help">先设置作息和教室，再录入课程。保存不会自动启用，返回列表切换启用状态。</p></el-form>
      <template v-if="editorTab === 'profiles'"><div class="ops-toolbar"><el-select v-model="profileId" aria-label="选择作息"><el-option v-for="profile in form.profiles" :key="profile.id" :label="profile.name" :value="profile.id" /></el-select><el-button :disabled="!writable || form.profiles.length >= 20" @click="addProfile()">新增作息</el-button><el-button :disabled="!writable || !selectedProfile" @click="addProfile(true)">复制</el-button><el-button :disabled="!writable || !selectedProfile" @click="removeProfile">删除</el-button></div><template v-if="selectedProfile"><el-form label-position="left"><el-form-item label="作息名称"><el-input v-model="selectedProfile.name" :disabled="!writable" maxlength="40" style="max-width:300px" /></el-form-item></el-form><el-table :data="selectedProfile.periods" class="ops-editor-table"><el-table-column label="课节名称" min-width="170"><template #default="{ row }"><el-input v-model="row.name" :disabled="!writable" maxlength="20" /></template></el-table-column><el-table-column label="开始时间" min-width="140"><template #default="{ row }"><el-input v-model="row.start" placeholder="08:30" :disabled="!writable" maxlength="5" /></template></el-table-column><el-table-column label="结束时间" min-width="140"><template #default="{ row }"><el-input v-model="row.end" placeholder="09:10" :disabled="!writable" maxlength="5" /></template></el-table-column><el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" :disabled="!writable" @click="selectedProfile.periods.splice($index,1)">移除</el-button></template></el-table-column></el-table><el-button :disabled="!writable || selectedProfile.periods.length >= 16" @click="addPeriod">添加课节</el-button><p class="ops-help">按时间顺序填写，课节不能重叠。移除已排课的课节或更换作息后，请同步调整课程。</p></template></template>
      <template v-if="editorTab === 'rooms'"><p class="ops-help">场地来自“场地与设备资产”。每间教室选择一套作息；清空关联前先移除该教室课程。</p><div class="ops-room-bindings"><div v-for="room in rooms" :key="room.id"><label :title="roomPath(room.id)">{{ room.name }}</label><el-select :model-value="form.roomProfiles[room.id] || ''" clearable :disabled="!writable" placeholder="未关联" @change="value => bind(room.id, value)"><el-option v-for="profile in form.profiles" :key="profile.id" :label="profile.name" :value="profile.id" /></el-select></div></div><el-empty v-if="!rooms.length" description="请先在场地目录创建教室" /></template>
      <template v-if="editorTab === 'lessons'"><div class="ops-toolbar"><el-select v-model="lessonRoom" clearable placeholder="全部教室" filterable @change="lessonPage = 1"><el-option v-for="room in boundRooms" :key="room.id" :label="room.name" :value="room.id" /></el-select><el-button :disabled="!writable || !boundRooms.length" @click="editLesson()">新增课程</el-button><span class="ops-spacer"></span><el-button :disabled="!form.id || dirty" @click="workbook(true)">Excel模板</el-button><el-button :disabled="!form.id || dirty" @click="workbook(false)"><el-icon><Download /></el-icon>导出</el-button><el-button :disabled="!writable || !form.id || dirty" :loading="importBusy" @click="fileInput.click()"><el-icon><Upload /></el-icon>Excel导入</el-button><input ref="fileInput" type="file" accept=".xlsx" hidden @change="importFile" /></div><p class="ops-help">Excel导入前请先保存当前修改，整批预览通过再提交；支持xlsx，不执行公式。</p><el-table :data="pagedLessons" max-height="380" empty-text="暂无课程"><el-table-column label="教室" min-width="160"><template #default="{ row }">{{ roomName(row.roomId) }}</template></el-table-column><el-table-column label="星期" width="85"><template #default="{ row }">{{ weekdays[row.day-1] }}</template></el-table-column><el-table-column label="课节" min-width="110"><template #default="{ row }">{{ periodName(row) }}</template></el-table-column><el-table-column prop="subject" label="科目" min-width="130" /><el-table-column prop="teacher" label="授课人" min-width="130" /><el-table-column label="操作" width="130"><template #default="{ row }"><el-button link type="primary" :disabled="!writable" @click="editLesson(row)">编辑</el-button><el-button link type="danger" :disabled="!writable" @click="form.lessons.splice(row.index,1)">删除</el-button></template></el-table-column></el-table><el-pagination v-model:current-page="lessonPage" :page-size="20" :total="filteredLessons.length" layout="total, prev, pager, next" /></template>
      <template #footer><span class="ops-help">{{ dirty ? '有未保存修改 · 保存时检查全量课程冲突' : '与已保存版本一致' }}</span><el-button @click="closeEditor(() => editorOpen = false)">关闭</el-button><el-button type="primary" :disabled="!writable || importBusy" :loading="busy" @click="save">保存课表</el-button></template>
    </el-dialog>
    <el-dialog v-model="lessonOpen" title="编辑课程" width="500px" :close-on-click-modal="false"><el-form label-position="top"><el-form-item label="教室"><el-select v-model="lesson.roomId" filterable @change="lesson.periodId = lessonPeriods[0]?.id || ''"><el-option v-for="room in boundRooms" :key="room.id" :label="room.name" :value="room.id" /></el-select></el-form-item><div class="ops-form-grid"><el-form-item label="星期"><el-select v-model="lesson.day"><el-option v-for="(day,index) in weekdays" :key="day" :label="day" :value="index + 1" /></el-select></el-form-item><el-form-item label="课节"><el-select v-model="lesson.periodId"><el-option v-for="period in lessonPeriods" :key="period.id" :label="`${period.name} ${period.start}`" :value="period.id" /></el-select></el-form-item></div><el-form-item label="科目"><el-input v-model="lesson.subject" maxlength="30" /></el-form-item><el-form-item label="授课人"><el-input v-model="lesson.teacher" maxlength="40" placeholder="可留空；不使用登录管理员代替" /></el-form-item></el-form><template #footer><el-button @click="lessonOpen = false">取消</el-button><el-button type="primary" @click="saveLesson">写入草稿</el-button></template></el-dialog>
    <el-dialog v-model="importOpen" title="Excel导入预览" width="760px" :close-on-click-modal="false"><template v-if="importPreview"><el-alert v-if="importPreview.errors.length" type="error" title="本批次不能导入" :closable="false" /><p v-for="e in importPreview.errors" :key="e" class="ops-help">{{ e }}</p><p>导入 {{ importPreview.rows.length }} 条，同教室、星期、课节覆盖，其他课程保留。</p><el-table :data="importPreview.rows" max-height="330"><el-table-column label="教室"><template #default="{ row }">{{ roomName(row.roomId) }}</template></el-table-column><el-table-column label="星期"><template #default="{ row }">{{ weekdays[row.day-1] }}</template></el-table-column><el-table-column prop="subject" label="科目" /><el-table-column prop="teacher" label="教师" /></el-table></template><template #footer><el-button @click="importOpen = false">取消</el-button><el-button type="primary" :disabled="!importPreview || !!importPreview.errors.length || dirty" :loading="busy" @click="confirmImport">整批导入并保存</el-button></template></el-dialog>
    <el-dialog v-model="currentOpen" title="当前 / 下节课程" width="760px"><p class="ops-help">按已启用计划的校园时区查询；课间显示下一课节，放学后不回退到当天早课。</p><el-table :data="currentLessons" empty-text="当前时段暂无课程"><el-table-column label="教室"><template #default="{ row }">{{ roomName(row.lesson.roomId) }}</template></el-table-column><el-table-column label="课程"><template #default="{ row }">{{ row.lesson.subject }}</template></el-table-column><el-table-column label="授课人"><template #default="{ row }">{{ row.lesson.teacher || '未填写' }}</template></el-table-column><el-table-column label="课节"><template #default="{ row }">{{ row.period.name }} {{ row.period.start }}<small class="ops-secondary">{{ row.upcoming ? '即将开始' : '正在上课' }}</small></template></el-table-column></el-table></el-dialog>
  </div>
</template>
