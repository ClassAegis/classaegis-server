<script setup>
defineOptions({ inheritAttrs: false })
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Download, Upload } from '@element-plus/icons-vue'
import TeachingNotice from './TeachingNotice.vue'
import { teachingKinds, copy, saveTeachingEntity, teachingDeleteReason, teachingCsv, parseTeachingCsv, commitTeachingImport } from '../../utils/teaching-workspace.js'
import { weekdays } from '../../utils/timetable.js'
import { downloadFile } from '../../utils/patrol.js'
const props = defineProps({ workspace: Object, rooms: Array, demoMode: Boolean, canWrite: Boolean })
const writable = computed(() => props.demoMode && props.canWrite)
const tab = ref('courses'), query = ref(''), dialog = ref(false), form = ref({}), error = ref(''), page = ref(1)
const rows = computed(() => props.workspace[tab.value].filter(r => `${r.name} ${r.code} ${r.subject || ''} ${r.className || ''}`.toLowerCase().includes(query.value.trim().toLowerCase())))
const paged = computed(() => rows.value.slice((page.value - 1) * 12, page.value * 12))
watch([tab, query], () => { page.value = 1 })
const teacherName = id => props.workspace.teachers.find(r => r.id === id)?.name || '未关联'
const roomName = id => props.rooms.find(r => r.id === id)?.name || '未关联'
function edit(row) {
  if (!writable.value) return
  form.value = row ? copy(row) : { id: '', code: '', name: '', subject: '', teacherId: '', capacity: 30, roomIds: [], className: '', courseId: '', roomId: '', studentIds: [], day: 3, start: '16:00', end: '16:40' }
  error.value = ''; dialog.value = true
}
function save() { if (!writable.value) return; error.value = saveTeachingEntity(tab.value, form.value, props.workspace, props.rooms); if (!error.value) { dialog.value = false; ElMessage.success('已保存到演示会话') } }
async function remove(row) {
  if (!writable.value) return
  const reason = teachingDeleteReason(tab.value, row, props.workspace)
  if (reason) return ElMessage.warning(reason)
  try { await ElMessageBox.confirm(`删除“${row.name}”？`, '删除确认', { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' }); props.workspace[tab.value] = props.workspace[tab.value].filter(r => r.id !== row.id) } catch { /* 取消 */ }
}
const fileInput = ref(null), importOpen = ref(false), preview = ref({ rows: [], errors: [] }), importKind = ref(''), busy = ref(false)
function exportRows(template = false) { downloadFile(`classaegis-${tab.value}${template ? '-template' : ''}.csv`, teachingCsv(tab.value, props.workspace, props.rooms, template), 'text/csv;charset=utf-8') }
async function readImport(event) {
  const file = event.target.files?.[0]; event.target.value = ''; if (!file || !writable.value) return
  importKind.value = tab.value; importOpen.value = true; busy.value = true; preview.value = { rows: [], errors: [] }
  try { if (file.size > 1024 * 1024) throw new Error('文件不能超过 1 MB'); const source = await file.text(); if (source.includes('\ufffd')) throw new Error('请使用 UTF-8 CSV'); preview.value = parseTeachingCsv(importKind.value, source, props.workspace, props.rooms) }
  catch (e) { preview.value.errors = [e.message] } finally { busy.value = false }
}
function commit() {
  if (!writable.value || busy.value || preview.value.errors.length || !preview.value.rows.length) return
  const error = commitTeachingImport(importKind.value, preview.value.rows, props.workspace, props.rooms)
  if (error) preview.value.errors = [error]
  else { importOpen.value = false; ElMessage.success(`已整批导入 ${preview.value.rows.length} 条`) }
}
</script>
<template>
  <div class="teaching-page">
    <div class="page-heading"><div><h1>课程与走班</h1><p>维护课程、师生与教学分组，让每一间教室有清晰的教学安排。</p></div><el-button type="primary" :disabled="!writable" @click="edit()"><el-icon><Plus /></el-icon>新增{{ teachingKinds[tab] }}</el-button></div>
    <TeachingNotice :demo-mode="demoMode" />
    <nav class="page-tabbar"><button v-for="(label, key) in teachingKinds" :key="key" :class="{ active: tab === key }" @click="tab = key">{{ label }}<span class="tab-count">{{ workspace[key].length }}</span></button></nav>
    <section class="teaching-panel">
      <div class="teaching-toolbar"><el-input v-model="query" clearable placeholder="搜索名称、编号或学科" aria-label="搜索教学资料"><template #prefix><el-icon><Search /></el-icon></template></el-input><span class="teaching-grow" /><el-button @click="exportRows(true)">下载模板</el-button><el-button :disabled="!writable || busy" @click="fileInput?.click()"><el-icon><Upload /></el-icon>导入 CSV</el-button><el-button @click="exportRows(false)"><el-icon><Download /></el-icon>导出</el-button><input ref="fileInput" type="file" accept=".csv" hidden @change="readImport" /></div>
      <div class="teaching-table"><el-table :key="tab" :data="paged">
        <el-table-column label="名称 / 编号" min-width="190"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="teaching-secondary">{{ row.code }}</small></template></el-table-column>
        <el-table-column v-if="tab === 'courses' || tab === 'teachers'" prop="subject" label="学科" min-width="100" />
        <el-table-column v-if="tab === 'courses' || tab === 'walkingGroups'" label="教师" min-width="110"><template #default="{ row }">{{ teacherName(row.teacherId) }}</template></el-table-column>
        <el-table-column v-if="tab === 'courses'" label="选课容量" width="100"><template #default="{ row }">{{ row.capacity }} 人</template></el-table-column>
        <el-table-column v-if="tab === 'teachers'" label="任教范围" min-width="250"><template #default="{ row }">{{ row.roomIds.map(roomName).join('、') || '尚未分配' }}</template></el-table-column>
        <el-table-column v-if="tab === 'students'" prop="className" label="行政班级" min-width="180" />
        <template v-if="tab === 'walkingGroups'"><el-table-column label="课程 / 教室" min-width="180"><template #default="{ row }">{{ workspace.courses.find(c => c.id === row.courseId)?.name }}<small class="teaching-secondary">{{ roomName(row.roomId) }}</small></template></el-table-column><el-table-column label="时段" min-width="170"><template #default="{ row }">{{ weekdays[row.day - 1] }} {{ row.start }}—{{ row.end }}</template></el-table-column><el-table-column label="学生 / 容量" width="110"><template #default="{ row }">{{ row.studentIds.length }} / {{ row.capacity }}</template></el-table-column></template>
        <el-table-column label="操作" width="135" fixed="right"><template #default="{ row }"><el-button text type="primary" :disabled="!writable" @click="edit(row)">编辑</el-button><el-button text type="danger" :disabled="!writable" @click="remove(row)">删除</el-button></template></el-table-column>
        <template #empty><el-empty description="暂无匹配资料" :image-size="56" /></template>
      </el-table></div>
      <div class="teaching-pagination"><small>共 {{ rows.length }} 条 · 走班按实际时间检查教师、教室与学生冲突</small><el-pagination v-model:current-page="page" :page-size="12" :total="rows.length" layout="prev, pager, next" /></div>
    </section>
    <p class="teaching-footnote">建议依次导入教师、学生、课程、走班。模板使用编号关联；整批校验通过后才写入。走班设置与正式学期课表分别维护。</p>
  </div>
  <el-dialog v-model="dialog" :title="`${form.id ? '编辑' : '新增'}${teachingKinds[tab]}`" width="620px" class="teaching-dialog" destroy-on-close>
    <el-form label-position="top" @submit.prevent="save"><div class="teaching-form-grid"><el-form-item label="编号" required><el-input v-model="form.code" maxlength="30" aria-label="教学资料编号" /></el-form-item><el-form-item label="名称" required><el-input v-model="form.name" maxlength="40" aria-label="教学资料名称" /></el-form-item></div>
      <el-form-item v-if="tab === 'courses' || tab === 'teachers'" label="学科" required><el-input v-model="form.subject" maxlength="30" /></el-form-item>
      <el-form-item v-if="tab === 'teachers'" label="任教教室"><el-select v-model="form.roomIds" multiple filterable><el-option v-for="r in rooms" :key="r.id" :value="r.id" :label="r.name || r.sn" /></el-select></el-form-item>
      <el-form-item v-if="tab === 'students'" label="行政班级" required><el-input v-model="form.className" maxlength="40" /></el-form-item>
      <template v-if="tab === 'courses' || tab === 'walkingGroups'"><el-form-item label="授课教师" required><el-select v-model="form.teacherId" filterable><el-option v-for="t in workspace.teachers" :key="t.id" :value="t.id" :label="`${t.name} · ${t.code}`" /></el-select></el-form-item><el-form-item label="人数上限" required><el-input-number v-model="form.capacity" :min="1" :max="300" /></el-form-item></template>
      <template v-if="tab === 'walkingGroups'"><div class="teaching-form-grid"><el-form-item label="课程" required><el-select v-model="form.courseId" filterable><el-option v-for="c in workspace.courses" :key="c.id" :value="c.id" :label="c.name" /></el-select></el-form-item><el-form-item label="教室" required><el-select v-model="form.roomId" filterable><el-option v-for="r in rooms" :key="r.id" :value="r.id" :label="r.name || r.sn" /></el-select></el-form-item></div><div class="teaching-form-grid three"><el-form-item label="星期"><el-select v-model="form.day"><el-option v-for="(d, i) in weekdays" :key="d" :value="i + 1" :label="d" /></el-select></el-form-item><el-form-item label="开始"><el-input v-model="form.start" type="time" /></el-form-item><el-form-item label="结束"><el-input v-model="form.end" type="time" /></el-form-item></div><el-form-item label="选课学生"><el-select v-model="form.studentIds" multiple filterable collapse-tags collapse-tags-tooltip><el-option v-for="s in workspace.students" :key="s.id" :value="s.id" :label="`${s.name} · ${s.code} · ${s.className}`" /></el-select></el-form-item></template>
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
    </el-form><template #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="save">保存</el-button></template>
  </el-dialog>
  <el-dialog v-model="importOpen" title="导入预览" width="650px" class="teaching-dialog" destroy-on-close :close-on-click-modal="false"><p>{{ teachingKinds[importKind] }} · {{ preview.rows.length }} 条有效数据，任何错误均阻止整批导入。只新增，不覆盖现有编号。</p><ul class="teaching-errors"><li v-for="e in preview.errors" :key="e">{{ e }}</li></ul><el-table :data="preview.rows.slice(0, 30)" max-height="300"><el-table-column prop="code" label="编号" /><el-table-column prop="name" label="名称" /></el-table><template #footer><el-button :disabled="busy" @click="importOpen = false">取消</el-button><el-button type="primary" :disabled="!writable || busy || !!preview.errors.length || !preview.rows.length" @click="commit">确认整批导入</el-button></template></el-dialog>
</template>
