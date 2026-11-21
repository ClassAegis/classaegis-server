<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessageBox } from 'element-plus'
import { Plus, Refresh, Download, Upload, OfficeBuilding, Grid, School, Monitor, Search } from '@element-plus/icons-vue'
import PageMetrics from '../PageMetrics.vue'
import { useOperations, csvValue, saveDownload } from './useOperations.js'
import { readCsv } from '../../utils/patrol-settings.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, demoRequest: Function, searchedPlace: String })
const emit = defineEmits(['place-search-applied'])
const places = ref([]), assets = ref([]), total = ref(0), page = ref(1), query = ref(''), placeId = ref(''), online = ref(''), tab = ref('assets')
const placeOpen = ref(false), assetOpen = ref(false), importOpen = ref(false), fileInput = ref(null), importRows = ref([]), importError = ref('')
const place = reactive({}), asset = reactive({})
const kindLabel = kind => ({ BUILDING: '楼栋', FLOOR: '楼层', ROOM: '教室' }[kind])
const rooms = computed(() => places.value.filter(p => p.kind === 'ROOM'))
const parents = computed(() => places.value.filter(p => p.kind === (place.kind === 'FLOOR' ? 'BUILDING' : 'FLOOR')))
const path = id => { const p = places.value.find(row => row.id === id); return p ? [p.parentId ? path(p.parentId) : '', p.name].filter(Boolean).join(' / ') : '' }
const { request, refresh, mutate, loading, busy, error, writable } = useOperations(props, async () => {
  const [p, a] = await Promise.all([request('/places'), request(`/assets?${new URLSearchParams({ q: query.value, placeId: placeId.value, offset: String((page.value - 1) * 20), limit: '20', ...(online.value === '' ? {} : { online: online.value }) })}`)])
  places.value = p; assets.value = a.items; total.value = a.total
})
defineExpose({ refresh })
watch(() => props.searchedPlace, id => {
  if (!id) return
  tab.value = 'assets'
  placeId.value = id
  query.value = ''
  online.value = ''
  search()
  emit('place-search-applied')
}, { immediate: true })
function editPlace(row) { Object.assign(place, row ? { ...row, parentId: row.parentId || '' } : { id: '', name: '', kind: 'BUILDING', parentId: '', gradeName: '', className: '', revision: 0 }); placeOpen.value = true }
async function savePlace() { if (await mutate(() => request(`/places${place.id ? '/' + place.id : ''}`, place.id ? 'PUT' : 'POST', place))) placeOpen.value = false }
async function removePlace(row) {
  try { await ElMessageBox.confirm(`删除“${path(row.id)}”？有关联设备、下级或课表时会拒绝删除。`, '删除场地', { type: 'warning' }) } catch { return }
  await mutate(() => request(`/places/${row.id}?revision=${row.revision}`, 'DELETE'), '场地已删除')
}
function editAsset(row) { Object.assign(asset, { id: row.id, name: row.name || row.sn, placeId: row.placeId || '', assetCode: row.assetCode || '', notes: row.notes || '', revision: row.revision }); assetOpen.value = true }
async function saveAsset() { if (await mutate(() => request(`/assets/${asset.id}`, 'PUT', asset))) assetOpen.value = false }
function search() { page.value = 1; refresh() }
function exportPage() { const rows = [['SN', '资产编号', '教室ID', '备注', '版本'], ...assets.value.map(row => [row.sn, row.assetCode, row.placeId, row.notes, row.revision])]; saveDownload('assets-current-page.csv', '\ufeff' + rows.map(row => row.map(csvValue).join(',')).join('\r\n')) }
async function importFile(event) {
  const file = event.target.files?.[0]; event.target.value = ''; if (!file) return
  importRows.value = []; importError.value = ''; importOpen.value = true
  try {
    if (file.size > 1024 * 1024) throw new Error('CSV最大1MiB')
    const rows = readCsv(await file.text())
    if (rows[0]?.cells.join('|') !== 'SN|资产编号|教室ID|备注|版本') throw new Error('请按导出的五列CSV填写，版本用于防止覆盖他人修改；首次填写用0')
    if (rows.length < 2 || rows.length > 101) throw new Error('每批导入1—100条')
    importRows.value = rows.slice(1).map((row, index) => {
      const [sn, assetCode, room, notes, revision] = row.cells
      if (row.cells.length !== 5 || !sn || !/^\d+$/.test(revision)) throw new Error(`第${index + 2}行格式无效`)
      return { sn, assetCode, placeId: room, notes, revision: Number(revision) }
    })
  } catch (e) { importError.value = e.message }
}
async function confirmImport() { if (!importError.value && importRows.value.length && await mutate(() => request('/assets/import', 'POST', { rows: importRows.value }), '资产已整批导入')) importOpen.value = false }
</script>

<template>
  <div class="ops-page assets-page">
    <header class="page-heading"><div><h1>场地与设备资产</h1><p>按楼栋、楼层和教室组织设备，维护资产归属。</p></div><el-button :loading="loading" @click="refresh"><el-icon><Refresh /></el-icon>刷新</el-button></header>
    <el-alert v-if="demoMode" title="交互演示 · 可维护场地、班级与资产，支持CSV导入导出；仅本次会话保存，刷新后重置。" type="info" :closable="false" />
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <PageMetrics label="场地与资产摘要" :items="[
      { label: '设备资产', value: loading ? null : total, unit: '台', note: '当前筛选条件下的设备总数', icon: Monitor },
      { label: '楼栋', value: loading ? null : places.filter(p => p.kind === 'BUILDING').length, unit: '栋', note: '校园场地目录', icon: OfficeBuilding, tone: 'violet' },
      { label: '楼层', value: loading ? null : places.filter(p => p.kind === 'FLOOR').length, unit: '层', note: '连接楼栋与教学空间', icon: Grid, tone: 'amber' },
      { label: '教室', value: loading ? null : rooms.length, unit: '间', note: '可关联班级与设备', icon: School, tone: 'green' }
    ]" />
    <el-tabs v-model="tab"><el-tab-pane label="设备资产" name="assets" /><el-tab-pane :label="`场地目录 · ${places.length}`" name="places" /></el-tabs>
    <section v-if="tab === 'assets'" class="ops-panel">
      <div class="ops-toolbar"><el-input v-model="query" :prefix-icon="Search" aria-label="搜索设备资产" placeholder="搜索名称、SN、资产编号" clearable @keyup.enter="search" @clear="search" /><el-select v-model="placeId" placeholder="全部场地" clearable filterable @change="search"><el-option v-for="p in places" :key="p.id" :label="path(p.id)" :value="p.id" /></el-select><el-select v-model="online" placeholder="全部状态" aria-label="资产连接状态" @change="search"><el-option label="全部状态" value="" /><el-option label="在线" value="true" /><el-option label="离线" value="false" /></el-select><el-button @click="search">查询</el-button><span class="ops-spacer"></span><el-button :disabled="!assets.length" @click="exportPage"><el-icon><Download /></el-icon>导出本页</el-button><el-button :disabled="!writable" @click="fileInput.click()"><el-icon><Upload /></el-icon>CSV导入</el-button><input ref="fileInput" type="file" accept=".csv" hidden @change="importFile" /></div>
      <el-table v-loading="loading" :data="assets" empty-text="暂无设备资产，请先激活设备"><el-table-column label="设备" min-width="190"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ row.sn }}</small></template></el-table-column><el-table-column prop="assetCode" label="资产编号" min-width="130" /><el-table-column label="所属场地" min-width="240"><template #default="{ row }">{{ path(row.placeId) || '未分配' }}<small v-if="row.gradeName || row.className" class="ops-secondary">{{ row.gradeName }} {{ row.className }}</small></template></el-table-column><el-table-column label="连接" width="100"><template #default="{ row }"><el-tag :type="row.online ? 'success' : 'info'" size="small">{{ row.online ? '在线' : '离线' }}</el-tag></template></el-table-column><el-table-column prop="notes" label="备注" min-width="150" show-overflow-tooltip /><el-table-column label="操作" width="90"><template #default="{ row }"><el-button link type="primary" :disabled="!writable" @click="editAsset(row)">编辑</el-button></template></el-table-column></el-table>
      <el-pagination v-model:current-page="page" :total="total" :page-size="20" layout="total, prev, pager, next" @current-change="refresh" />
    </section>
    <section v-else class="ops-panel"><div class="ops-toolbar"><p>楼栋 → 楼层 → 教室</p><span class="ops-spacer"></span><el-button type="primary" :disabled="!writable" @click="editPlace()"><el-icon><Plus /></el-icon>新增场地</el-button></div><el-table :data="places" empty-text="暂无场地，先创建楼栋"><el-table-column label="场地路径" min-width="260"><template #default="{ row }">{{ path(row.id) }}</template></el-table-column><el-table-column label="类型" width="100"><template #default="{ row }">{{ kindLabel(row.kind) }}</template></el-table-column><el-table-column prop="gradeName" label="年级" /><el-table-column prop="className" label="班级" /><el-table-column prop="deviceCount" label="设备数" width="100" /><el-table-column label="操作" width="150"><template #default="{ row }"><el-button link type="primary" :disabled="!writable" @click="editPlace(row)">编辑</el-button><el-button link type="danger" :disabled="!writable" @click="removePlace(row)">删除</el-button></template></el-table-column></el-table></section>
    <el-dialog v-model="placeOpen" :title="place.id ? '编辑场地' : '新增场地'" width="500px" :close-on-click-modal="false"><el-form label-position="top"><el-form-item label="类型"><el-select v-model="place.kind" :disabled="Boolean(place.id)" @change="place.parentId = ''; place.gradeName = ''; place.className = ''"><el-option v-for="kind in ['BUILDING','FLOOR','ROOM']" :key="kind" :label="kindLabel(kind)" :value="kind" /></el-select></el-form-item><el-form-item label="名称"><el-input v-model="place.name" maxlength="80" /></el-form-item><el-form-item v-if="place.kind !== 'BUILDING'" label="上级场地"><el-select v-model="place.parentId" filterable><el-option v-for="p in parents" :key="p.id" :label="path(p.id)" :value="p.id" /></el-select></el-form-item><div v-if="place.kind === 'ROOM'" class="ops-form-grid"><el-form-item label="年级"><el-input v-model="place.gradeName" maxlength="40" /></el-form-item><el-form-item label="班级"><el-input v-model="place.className" maxlength="40" /></el-form-item></div></el-form><template #footer><el-button @click="placeOpen = false">取消</el-button><el-button type="primary" :loading="busy" @click="savePlace">保存</el-button></template></el-dialog>
    <el-dialog v-model="assetOpen" title="编辑设备资产" width="520px" :close-on-click-modal="false"><p>{{ asset.name }}</p><el-form label-position="top"><el-form-item label="资产编号"><el-input v-model="asset.assetCode" maxlength="80" /></el-form-item><el-form-item label="所属教室"><el-select v-model="asset.placeId" clearable filterable><el-option v-for="r in rooms" :key="r.id" :label="path(r.id)" :value="r.id" /></el-select></el-form-item><el-form-item label="备注"><el-input v-model="asset.notes" type="textarea" maxlength="500" /></el-form-item></el-form><template #footer><el-button @click="assetOpen = false">取消</el-button><el-button type="primary" :loading="busy" @click="saveAsset">保存</el-button></template></el-dialog>
    <el-dialog v-model="importOpen" title="资产导入预览" width="720px"><el-alert v-if="importError" :title="importError" type="error" :closable="false" /><p>共 {{ importRows.length }} 条，整批校验通过才写入；不会创建或激活新设备。</p><el-table :data="importRows" max-height="300"><el-table-column prop="sn" label="SN" /><el-table-column prop="assetCode" label="资产编号" /><el-table-column label="教室"><template #default="{ row }">{{ path(row.placeId) || row.placeId || '未分配' }}</template></el-table-column><el-table-column prop="revision" label="版本" width="80" /></el-table><template #footer><el-button @click="importOpen = false">取消</el-button><el-button type="primary" :disabled="!!importError || !importRows.length" :loading="busy" @click="confirmImport">整批导入</el-button></template></el-dialog>
  </div>
</template>
