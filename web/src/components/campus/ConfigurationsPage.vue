<script setup>
import { computed, onActivated, onDeactivated, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, ArrowRight, Delete } from '@element-plus/icons-vue'
import DevicePicker from './DevicePicker.vue'
import CampusPager from './CampusPager.vue'
import { campusGet, useCampusLoader } from './useCampus.js'
import { buildConfigPatch, configDiff, configValue, errorMessage, label, normalize, notificationModes, pretty, tone } from '../../utils/campus.js'
import { formatTimestamp } from '../../utils/datetime.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean })
const rows = ref([]), offset = ref(0), query = ref(''), stateFilter = ref('')
const editorOpen = ref(false), selected = ref([]), stage = ref('edit'), preview = ref(null), busy = ref(false), actionError = ref(''), applied = ref(null)
const detailOpen = ref(false), detail = ref(null), selectedDevice = ref(null), detailError = ref(''), detailLoading = ref(false)
const blank = () => ({ volumeEnabled: false, volume: 65, mutedEnabled: false, muted: false, modeEnabled: false, defaultMode: 'normal', ttlEnabled: false, ttlSeconds: 30, quietEnabled: false, timeZone: 'Asia/Shanghai', quietHours: [] })
const form = reactive(blank()), now = ref(Date.now())
let clock
onActivated(() => { now.value = Date.now(); clock = setInterval(() => { now.value = Date.now() }, 1000) })
onDeactivated(() => clearInterval(clock)); onBeforeUnmount(() => clearInterval(clock))
const writable = computed(() => props.canWrite && !props.demoMode)
const effectiveState = row => row.lastSyncAt ? row.state : 'PENDING'
const visibleRows = computed(() => rows.value.filter(row => (!stateFilter.value || effectiveState(row) === stateFilter.value) && `${row.name || ''} ${row.sn || ''} ${row.deviceId}`.toLowerCase().includes(query.value.trim().toLowerCase())))
const changedCount = computed(() => preview.value?.entries.filter(row => row.changed).length || 0)
const remaining = computed(() => Math.max(0, Math.ceil(((preview.value?.expiresAt || 0) - now.value) / 1000)))
const { loading, error, refresh } = useCampusLoader(async () => {
  rows.value = await campusGet(props, `/device-configurations?offset=${offset.value}&limit=20`) || []
  if (detailOpen.value && selectedDevice.value) await loadDetail(selectedDevice.value.deviceId)
})
defineExpose({ refresh })
function page(value) { offset.value = value; refresh() }
function name(id) { return selected.value.find(row => row.id === id)?.name || rows.value.find(row => row.deviceId === id)?.name || id }
function openEditor() { Object.assign(form, blank()); selected.value = []; preview.value = null; applied.value = null; actionError.value = ''; stage.value = 'edit'; editorOpen.value = true }
async function makePreview() {
  if (busy.value || !props.canWrite) return
  actionError.value = ''
  try {
    if (!selected.value.length || selected.value.length > 100) throw new Error('请选择 1～100 台设备')
    const patch = buildConfigPatch(form)
    busy.value = true
    if (props.demoMode) {
      const entries = await Promise.all(selected.value.map(async device => {
        const row = await campusGet(props, `/device-configurations/${device.id}`), before = row?.desired || {}, after = structuredClone(before)
        for (const section of Object.keys(patch)) after[section] = { ...before[section], ...patch[section] }
        return { deviceId: device.id, revision: row?.revision || 0, before, after, changed: JSON.stringify(before) !== JSON.stringify(after) }
      }))
      preview.value = { previewId: 'demo-preview', expiresAt: Date.now() + 600000, entries }
    } else preview.value = normalize(await props.api('/api/v1/device-configurations/preview', { method: 'POST', body: JSON.stringify({ deviceIds: selected.value.map(row => row.id), patch }) }))
    stage.value = 'preview'; now.value = Date.now()
  } catch (reason) { actionError.value = errorMessage(reason) }
  finally { busy.value = false }
}
async function apply() {
  if (busy.value || !writable.value || !preview.value || !remaining.value) return
  busy.value = true; actionError.value = ''
  try {
    applied.value = normalize(await props.api(`/api/v1/device-configurations/previews/${preview.value.previewId}/apply`, { method: 'POST' }))
    stage.value = 'done'; ElMessage.success('期望配置已保存，等待设备同步确认'); await refresh()
  } catch (reason) {
    if (reason.status === 409) { preview.value = null; stage.value = 'edit'; actionError.value = '设备版本已变化或预览已过期，本批未提交。请重新生成预览。' }
    else actionError.value = `${errorMessage(reason)}。可重试同一预览，服务端不会重复增加版本。`
  } finally { busy.value = false }
}
async function loadDetail(id) { try { detail.value = await campusGet(props, `/device-configurations/${id}`); detailError.value = '' } catch (reason) { detailError.value = reason.message } }
async function openDetail(row) { selectedDevice.value = row; detail.value = null; detailOpen.value = true; detailLoading.value = true; await loadDetail(row.deviceId); detailLoading.value = false }
const observedDiff = computed(() => detail.value ? configDiff(detail.value.desired, detail.value.observed).filter(row => row.key.startsWith('audio.')).map(row => ({ ...row, changed: row.changed && Object.hasOwn(detail.value.desired?.audio || {}, row.key.split('.')[1]) })) : [])
</script>

<template>
  <div class="campus-page">
    <div class="page-heading"><div><h1>设备配置</h1><p>统一设置校园设备，持续核对实际运行状态。</p></div><div class="campus-actions"><el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button><el-button type="primary" :icon="Plus" :disabled="!canWrite" @click="openEditor">批量配置</el-button></div></div>
    <el-alert v-if="demoMode" title="只读演示 · 可选择设备并生成示例变更预览，提交配置不会执行。" type="info" :closable="false" />
    <el-alert v-else-if="!canWrite" title="当前为只读审计账号，可查看配置与对账结果。" type="info" :closable="false" />
    <el-alert v-if="error" :title="`加载失败：${error}`" type="error" :closable="false" />
    <div class="campus-stats"><div v-for="state in ['APPLIED', 'PENDING', 'DRIFTED', 'FAILED']" :key="state"><span>{{ label(state) }} · 本页</span><strong :class="{ 'campus-warning': state === 'DRIFTED', 'campus-danger': state === 'FAILED' }">{{ rows.filter(row => effectiveState(row) === state).length }}<small>台</small></strong></div></div>
    <div class="panel campus-panel"><div class="campus-toolbar"><div class="campus-filters"><el-input v-model="query" clearable placeholder="筛选本页设备 / SN" aria-label="筛选配置设备" /><el-select v-model="stateFilter" clearable placeholder="全部对账状态" aria-label="配置状态"><el-option v-for="state in ['APPLIED', 'PENDING', 'DRIFTED', 'FAILED']" :key="state" :label="label(state)" :value="state" /></el-select></div><span class="campus-muted">设备每 15 秒同步配置</span></div>
      <el-table v-loading="loading" :data="visibleRows" empty-text="暂无设备配置记录"><el-table-column label="设备" min-width="200"><template #default="{ row }"><button class="campus-row-link" @click="openDetail(row)">{{ row.name || row.sn || row.deviceId }}</button><small class="campus-subline">{{ row.sn || row.deviceId }}</small></template></el-table-column><el-table-column label="期望 / 已应用版本" min-width="150"><template #default="{ row }"><span class="campus-strong">v{{ row.revision }}</span><span class="campus-muted"> / v{{ row.appliedRevision }}</span></template></el-table-column><el-table-column label="对账状态" width="120"><template #default="{ row }"><el-tag :type="tone(effectiveState(row))">{{ row.lastSyncAt ? label(row.state) : row.revision ? '待首次同步' : '尚未同步' }}</el-tag></template></el-table-column><el-table-column label="音量 · 期望 / 实测" min-width="155"><template #default="{ row }">{{ configValue('audio.volume', row.desired?.audio?.volume) }}<span class="campus-muted"> / {{ row.observed?.audio?.volume === undefined ? '未上报' : `${row.observed.audio.volume}%` }}</span></template></el-table-column><el-table-column label="最近同步" min-width="175"><template #default="{ row }">{{ row.lastSyncAt ? formatTimestamp(row.lastSyncAt) : '尚未同步' }}</template></el-table-column><el-table-column label="操作" width="90" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="openDetail(row)">查看对账</el-button></template></el-table-column></el-table>
      <CampusPager :offset="offset" :count="rows.length" :loading="loading" @change="page" />
    </div><p class="campus-hint">“已对齐”表示已确认版本且受控音频字段实测一致；从未同步的设备单独标明。未勾选的配置字段保持原值。</p>

    <el-dialog v-model="editorOpen" title="批量配置设备" width="960px" class="campus-dialog" :close-on-click-modal="false" :show-close="!busy" :close-on-press-escape="!busy">
      <div class="campus-steps"><span :class="{ active: stage === 'edit' }">1 选择与设置</span><el-icon><ArrowRight /></el-icon><span :class="{ active: stage === 'preview' }">2 核对变更</span><el-icon><ArrowRight /></el-icon><span :class="{ active: stage === 'done' }">3 等待设备应用</span></div>
      <el-alert v-if="actionError" :title="actionError" type="error" :closable="false" />
      <div v-if="stage === 'edit'" class="campus-compose-grid">
        <div><h3 class="campus-section-title">目标设备</h3><DevicePicker v-model="selected" :api="api" :demo-mode="demoMode" :disabled="busy" /><div class="campus-note">按需修改<p>只应用已勾选字段。静默时段整体替换；留空并提交会清空原时段。</p></div></div>
        <el-form label-position="top" :disabled="busy"><h3 class="campus-section-title">音频设置</h3><div class="campus-config-field"><el-checkbox v-model="form.volumeEnabled">设置音量</el-checkbox><el-input-number v-model="form.volume" :disabled="!form.volumeEnabled" :min="0" :max="100" aria-label="目标音量" /></div><div class="campus-config-field"><el-checkbox v-model="form.mutedEnabled">设置静音</el-checkbox><el-switch v-model="form.muted" :disabled="!form.mutedEnabled" active-text="静音" inactive-text="有声" /></div><h3 class="campus-section-title">通知策略</h3><div class="campus-config-field"><el-checkbox v-model="form.modeEnabled">默认显示方式</el-checkbox><el-select v-model="form.defaultMode" :disabled="!form.modeEnabled" aria-label="默认通知方式"><el-option v-for="[value, text] in notificationModes" :key="value" :label="text" :value="value" /></el-select></div><div class="campus-config-field"><el-checkbox v-model="form.ttlEnabled">默认时长（秒）</el-checkbox><el-input-number v-model="form.ttlSeconds" :disabled="!form.ttlEnabled" :min="1" :max="300" /></div><el-checkbox v-model="form.quietEnabled">替换静默时段与时区</el-checkbox><div v-if="form.quietEnabled" class="campus-quiet-editor"><el-form-item label="时区"><el-input v-model="form.timeZone" placeholder="Asia/Shanghai" /></el-form-item><div v-for="(row, index) in form.quietHours" :key="index" class="campus-time-row"><el-time-select v-model="row.start" start="00:00" end="23:59" step="00:05" placeholder="开始" :aria-label="`时段${index + 1}开始`" /><span>至</span><el-time-select v-model="row.end" start="00:00" end="23:59" step="00:05" placeholder="结束" :aria-label="`时段${index + 1}结束`" /><el-button text :icon="Delete" :aria-label="`移除时段${index + 1}`" @click="form.quietHours.splice(index, 1)" /></div><el-button :icon="Plus" :disabled="form.quietHours.length >= 12" @click="form.quietHours.push({ start: '08:00', end: '08:45' })">添加时段</el-button><p class="campus-hint">支持跨午夜，最多 12 组；当前 {{ form.quietHours.length }} 组。</p></div></el-form>
      </div>
      <template v-else-if="stage === 'preview' && preview"><div class="campus-preview-summary"><div><strong>{{ changedCount }}</strong> 台将修改 <span> / 共 {{ preview.entries.length }} 台</span></div><el-tag :type="remaining ? 'info' : 'danger'">{{ remaining ? `预览剩余 ${Math.floor(remaining / 60)} 分 ${remaining % 60} 秒` : '预览已过期，请返回重新生成' }}</el-tag></div><el-alert v-if="demoMode" title="这是本地示例预览，没有写入服务端。" type="info" :closable="false" /><div class="campus-preview-list"><article v-for="entry in preview.entries" :key="entry.deviceId" class="campus-preview-device"><div class="campus-section-heading"><strong>{{ name(entry.deviceId) }}</strong><span class="campus-muted">v{{ entry.revision }} → v{{ entry.revision + (entry.changed ? 1 : 0) }}</span></div><table v-if="entry.changed" class="campus-diff-table"><thead><tr><th>配置项</th><th>当前期望</th><th>提交后期望</th></tr></thead><tbody><tr v-for="diff in configDiff(entry.before, entry.after, true)" :key="diff.key"><td>{{ diff.name }}</td><td>{{ diff.before }}</td><td class="campus-diff-new">{{ diff.after }}</td></tr></tbody></table><p v-else class="campus-muted">配置未变化，不增加版本。</p></article></div><p class="campus-hint">提交时会再次核验全部设备版本；任意冲突整批撤销。保存成功后，设备上线同步配置。</p></template>
      <div v-else-if="stage === 'done'" class="campus-success"><el-result icon="success" title="期望配置已保存" sub-title="保存成功不代表设备已经应用，可在对账列表追踪实际状态。" /><p>{{ applied?.entries.filter(entry => entry.changed).length || 0 }} 台设备版本已更新。</p></div>
      <template #footer><el-button :disabled="busy" @click="editorOpen = false">{{ stage === 'done' ? '完成' : '关闭' }}</el-button><template v-if="stage === 'edit'"><el-button type="primary" :loading="busy" :disabled="!canWrite" @click="makePreview">生成变更预览</el-button></template><template v-else-if="stage === 'preview'"><el-button :disabled="busy" @click="stage = 'edit'; preview = null; actionError = ''">返回修改</el-button><el-button type="primary" :loading="busy" :disabled="!writable || !remaining" @click="apply">{{ demoMode ? '演示模式不可提交' : '确认提交配置' }}</el-button></template></template>
    </el-dialog>

    <el-drawer v-model="detailOpen" title="配置对账" size="min(760px, 100vw)" class="campus-drawer"><div v-loading="detailLoading"><el-alert v-if="detailError" :title="detailError" type="error" :closable="false" /><template v-if="detail"><div class="campus-detail-heading"><h2>{{ selectedDevice?.name || selectedDevice?.sn || detail.deviceId }}</h2><p>期望 v{{ detail.revision }} / 已应用 v{{ detail.appliedRevision }} · {{ detail.lastSyncAt ? formatTimestamp(detail.lastSyncAt) : '尚未同步' }}</p><el-tag :type="tone(detail.lastSyncAt ? detail.state : 'PENDING')">{{ detail.lastSyncAt ? label(detail.state) : '尚未同步' }}</el-tag></div><el-alert v-if="detail.error" :title="detail.error" type="error" :closable="false" /><div class="campus-section-heading"><h3>音频实测对账</h3><el-button link type="primary" @click="loadDetail(detail.deviceId)">刷新对账</el-button></div><table class="campus-diff-table"><thead><tr><th>配置项</th><th>期望值</th><th>实测值</th></tr></thead><tbody><tr v-for="diff in observedDiff" :key="diff.key"><td>{{ diff.name }}</td><td>{{ diff.before }}</td><td :class="{ 'campus-warning': diff.changed }">{{ diff.after === '未配置' ? '未上报' : diff.after }}</td></tr><tr v-if="!observedDiff.length"><td colspan="3">尚无音频配置或实测数据</td></tr></tbody></table><p class="campus-hint">通知策略通过已应用版本确认，设备仅上报音频实测。未受控字段仅供查看。</p><div class="campus-form-row"><div><h3 class="campus-section-title">期望配置</h3><pre class="campus-json">{{ pretty(detail.desired) }}</pre></div><div><h3 class="campus-section-title">实际状态上报</h3><pre class="campus-json">{{ pretty(detail.observed) }}</pre></div></div></template></div></el-drawer>
  </div>
</template>
