<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { Plus, Refresh, Upload } from '@element-plus/icons-vue'
import DevicePicker from '../campus/DevicePicker.vue'
import { useOperations, stateLabel, formatInZone } from './useOperations.js'
import { formatTimestamp } from '../../utils/datetime.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, userKey: String, demoRequest: Function })
const rows = ref([]), query = ref(''), editorOpen = ref(false), selectedDevices = ref([]), preview = ref([]), history = ref([]), historyOpen = ref(false), historyId = ref(''), historyPage = ref(1)
const pendingKey = `classaegis_schedule_pending:${props.demoMode ? 'demo' : 'live'}:${props.userKey}`
function readPending() { try { const value = JSON.parse(sessionStorage.getItem(pendingKey) || '{}'); return value && typeof value === 'object' && !Array.isArray(value) ? value : {} } catch { return {} } }
const bellInput = ref(null), readingBell = ref(false), audioInput = ref(null), audioLibrary = ref([]), uploadingAudio = ref(false)
const form = reactive({}), pendingRuns = reactive(readPending())
function storePending() { try { sessionStorage.setItem(pendingKey, JSON.stringify(pendingRuns)) } catch { /* 内存中仍保留本次请求标识。 */ } }
const types = [['DEVICE_INFO','查询设备信息'], ['LOCK_SCREEN','锁屏'], ['UNLOCK_SCREEN','解锁'], ['SET_VOLUME','设置音量'], ['REBOOT','重启'], ['PREFLIGHT','课前设备自检'], ...(!props.demoMode ? [['PLAY_BELL','播放铃声'], ['PLAY_LISTENING','播放听力素材'], ['SHOW_COUNTDOWN','展示倒计日']] : [])]
const defaultChecks = { network: true, audio: true, disk: true, client: true, diskMin: 5, latencyMax: 10000 }
const typeLabel = type => types.find(row => row[0] === type)?.[1] || type
const visibleRows = computed(() => rows.value.filter(row => row.name.includes(query.value.trim())))
const { request, refresh, mutate, loading, busy, error, writable } = useOperations(props, async () => { rows.value = await request('/schedules'); if (!props.demoMode) audioLibrary.value = await request('/listening-audio'); if (historyOpen.value) await loadHistory() })
defineExpose({ refresh })
const today = () => new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Shanghai' })
function edit(row) {
  Object.assign(form, row ? { id: row.id, name: row.name, revision: row.revision, enabled: row.enabled, ...JSON.parse(JSON.stringify(row.definition)), followCalendar: row.definition.followCalendar ?? true, volume: row.definition.payload.volume ?? 50 } : { id: '', name: '', revision: 0, enabled: false, followCalendar: true, type: 'DEVICE_INFO', days: [1,2,3,4,5], time: '18:00', zone: 'Asia/Shanghai', startDate: today(), endDate: '2027-12-31', validSeconds: 600, volume: 50 })
  if (!row && !props.demoMode && new URLSearchParams(location.search).get('action') === 'bell') form.type = 'PLAY_BELL'
  form.assetId = row?.definition.payload.assetId ?? ''
  form.countdownDate = row?.definition.payload.date ?? today()
  form.countdownTitle = row?.definition.payload.title ?? ''
  form.countdownTtl = row?.definition.payload.ttlSeconds ?? 60
  form.loops = row?.definition.payload.loops ?? 1
  form.wav = row?.definition.payload.wav || ''
  form.checks = { ...defaultChecks, ...(row?.definition.type === 'PREFLIGHT' ? row.definition.payload : {}) }
  selectedDevices.value = row ? row.definition.deviceIds.map(id => ({ id, name: id })) : []; preview.value = []; editorOpen.value = true
}
async function uploadAudio(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (!file) return
  if (file.size > 4800044) { error.value = 'PCM WAV 最长 5 分钟'; return }
  uploadingAudio.value = true
  error.value = ''
  try {
    const item = await props.api('/api/v1/ops/listening-audio?name=' + encodeURIComponent(file.name), {
      method: 'POST', headers: { 'Content-Type': 'audio/wav' }, body: file,
    })
    form.assetId = item.id
    audioLibrary.value = await request('/listening-audio')
    preview.value = []
  } catch (reason) { error.value = reason.message }
  finally { uploadingAudio.value = false }
}
function definition() {
  const asset = audioLibrary.value.find(item => item.id === form.assetId)
  return { type: form.type, payload: form.type === 'PLAY_LISTENING' ? { assetId: form.assetId, sha256: asset?.sha256 || '' } : form.type === 'SHOW_COUNTDOWN' ? { title: form.countdownTitle, date: form.countdownDate, zone: form.zone, ttlSeconds: form.countdownTtl } : form.type === 'PLAY_BELL' ? { loops: form.loops, ...(form.wav ? { wav: form.wav } : {}) } : form.type === 'PREFLIGHT' ? { ...form.checks } : form.type === 'SET_VOLUME' ? { volume: form.volume } : {}, deviceIds: selectedDevices.value.map(row => row.id), days: form.days, followCalendar: form.followCalendar, time: form.time, zone: form.zone, startDate: form.startDate, endDate: form.endDate, validSeconds: form.validSeconds } }
async function loadBell(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (!file) return
  if (file.size < 44 || file.size > 24576) {
    error.value = '请选择 24 KiB 以内的 PCM WAV 文件'
    return
  }
  readingBell.value = true
  error.value = ''
  try {
    const bytes = new Uint8Array(await file.arrayBuffer())
    const header = new DataView(bytes.buffer)
    const ascii = (offset, size) => String.fromCharCode(...bytes.subarray(offset, offset + size))
    if (ascii(0, 4) !== 'RIFF' || ascii(8, 8) !== 'WAVEfmt ' || header.getUint32(16, true) !== 16 ||
      header.getUint16(20, true) !== 1 || header.getUint16(22, true) !== 1 || header.getUint32(24, true) !== 8000 ||
      header.getUint16(34, true) !== 16 || ascii(36, 4) !== 'data' || header.getUint32(40, true) !== bytes.length - 44 || bytes.length % 2 !== 0 || bytes.length === 44) {
      throw new Error('铃声须为 8 kHz、16 位、单声道 PCM WAV')
    }
    form.wav = btoa(String.fromCharCode(...bytes))
    preview.value = []
  } catch (reason) { error.value = reason.message }
  finally { readingBell.value = false }
}
async function check() {
  try { preview.value = (await request('/schedules/preview', 'POST', { definition: definition() })).nextRuns }
  catch (e) { error.value = e.message; preview.value = [] }
}
async function save() {
  if (form.enabled && form.type === 'REBOOT') { try { await ElMessageBox.confirm('此计划将周期性重启所选设备，请确认执行时段不会影响教学。', '启用重启计划', { type: 'warning' }) } catch { return } }
  const body = { name: form.name, revision: form.revision, enabled: form.enabled, definition: definition() }
  if (await mutate(() => request(`/schedules${form.id ? '/' + form.id : ''}`, form.id ? 'PUT' : 'POST', body))) editorOpen.value = false
}
async function toggle(row) {
  if (!row.enabled) { try { await ElMessageBox.confirm(`启用“${row.name}”？下一次按计划时区执行，不补跑历史任务。`, '启用周期计划') } catch { return } }
  await mutate(() => request(`/schedules/${row.id}`, 'PUT', { name: row.name, definition: row.definition, revision: row.revision, enabled: !row.enabled }), row.enabled ? '计划已停用' : '计划已启用')
}
async function run(row) {
  try { await ElMessageBox.confirm(`立即对${row.definition.deviceIds.length}台设备执行“${typeLabel(row.definition.type)}”？这会创建独立指令任务。`, '手动执行计划', { type: 'warning' }) } catch { return }
  if (!pendingRuns[row.id]) { pendingRuns[row.id] = crypto.randomUUID(); storePending() }
  if (await mutate(() => request(`/schedules/${row.id}/run`, 'POST', { requestId: pendingRuns[row.id] }), '执行请求已持久化，请查看逐设备结果')) { delete pendingRuns[row.id]; storePending(); await openHistory(row) }
}
async function loadHistory() { history.value = await request(`/schedules/${historyId.value}/runs?offset=${(historyPage.value - 1) * 20}&limit=20`) }
async function openHistory(row) { historyId.value = row.id; historyPage.value = 1; historyOpen.value = true; try { await loadHistory() } catch (e) { error.value = e.message } }
const times = row => `${row.definition.days.map(day => ['一','二','三','四','五','六','日'][day - 1]).join('、')} ${row.definition.time}`
</script>

<template>
  <div class="ops-page"><header class="page-heading"><div><h1>周期控制计划</h1><p>让校内控制按时运行，任务与执行结果持久保存。</p></div><div class="ops-inline"><el-button :loading="loading" @click="refresh"><el-icon><Refresh /></el-icon>刷新</el-button><el-button type="primary" :disabled="!writable" @click="edit()"><el-icon><Plus /></el-icon>创建计划</el-button></div></header>
    <el-alert v-if="demoMode" title="交互演示 · 可创建、编辑、启停和模拟执行；不会自动调度或下发设备，刷新后重置。失败后可点“执行一次”模拟人工重发。" type="info" :closable="false" /><el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section class="ops-panel"><div class="ops-toolbar"><el-input v-model="query" placeholder="搜索计划名称" clearable /><span class="ops-spacer"></span><p>超过5分钟的漏执行时段记录为跳过，不集中补跑。</p></div><el-table v-loading="loading" :data="visibleRows" empty-text="暂无周期计划"><el-table-column label="计划" min-width="190"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ typeLabel(row.definition.type) }} · {{ row.definition.deviceIds.length }} 台设备</small></template></el-table-column><el-table-column label="执行时段" min-width="210"><template #default="{ row }">每周{{ times(row) }}<small class="ops-secondary">{{ row.definition.zone }}</small></template></el-table-column><el-table-column label="下次执行" min-width="180"><template #default="{ row }">{{ row.enabled ? (row.nextRunAt ? formatInZone(row.nextRunAt, row.definition.zone) : '暂无可执行时段') : '已停用' }}</template></el-table-column><el-table-column label="状态" width="90"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'" size="small">{{ row.enabled ? '启用' : '停用' }}</el-tag></template></el-table-column><el-table-column label="操作" min-width="260"><template #default="{ row }"><el-button link type="primary" :disabled="!writable" @click="edit(row)">编辑</el-button><el-button link :disabled="!writable || busy" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</el-button><el-button link :disabled="!writable || busy" @click="run(row)">{{ pendingRuns[row.id] ? '重试本次请求' : '执行一次' }}</el-button><el-button link type="primary" @click="openHistory(row)">执行记录</el-button></template></el-table-column></el-table></section>
    <el-dialog v-model="editorOpen" destroy-on-close :title="form.id ? '编辑周期计划' : '创建周期计划'" width="760px" :close-on-click-modal="false"><el-form label-position="top"><div class="ops-form-grid"><el-form-item label="计划名称"><el-input v-model="form.name" maxlength="80" /></el-form-item><el-form-item label="控制动作"><el-select v-model="form.type" @change="preview = []"><el-option v-for="[value,label] in types" :key="value" :value="value" :label="label" /></el-select></el-form-item><el-form-item label="执行时间"><el-time-picker v-model="form.time" value-format="HH:mm" format="HH:mm" :clearable="false" @change="preview = []" /></el-form-item><el-form-item label="计划时区"><el-select v-model="form.zone" filterable allow-create @change="preview = []"><el-option label="中国标准时间 · Asia/Shanghai" value="Asia/Shanghai" /><el-option label="UTC" value="UTC" /></el-select></el-form-item><el-form-item label="开始日期"><el-date-picker v-model="form.startDate" value-format="YYYY-MM-DD" @change="preview = []" /></el-form-item><el-form-item label="结束日期"><el-date-picker v-model="form.endDate" value-format="YYYY-MM-DD" @change="preview = []" /></el-form-item></div><el-form-item label="执行星期"><el-checkbox-group v-model="form.days" @change="preview = []"><el-checkbox v-for="(day,i) in ['一','二','三','四','五','六','日']" :key="day" :value="i+1">周{{ day }}</el-checkbox></el-checkbox-group></el-form-item><div class="ops-form-grid"><el-form-item v-if="form.type === 'PLAY_BELL'" label="播放遍数"><el-input-number v-model="form.loops" :min="1" :max="10" /></el-form-item><el-form-item v-if="form.type === 'PLAY_BELL'" label="铃声来源"><div class="ops-inline"><input ref="bellInput" type="file" accept=".wav,audio/wav" hidden @change="loadBell" /><el-button :icon="Upload" :loading="readingBell" @click="bellInput.click()">{{ form.wav ? '更换 WAV' : '选用 WAV' }}</el-button><el-button v-if="form.wav" @click="form.wav=''; preview=[]">切回系统铃声</el-button><span v-else>Windows 系统铃声</span><audio v-if="form.wav" controls preload="none" :src="'data:audio/wav;base64,' + form.wav" /></div></el-form-item><el-form-item v-else label="指令有效期（秒）"><el-input-number v-model="form.validSeconds" :min="30" :max="86400" /></el-form-item><el-form-item v-if="form.type === 'SET_VOLUME'" label="音量"><el-slider v-model="form.volume" show-input /></el-form-item><el-form-item label="跟随校历"><el-switch v-model="form.followCalendar" @change="preview = []" /></el-form-item><el-form-item label="保存后启用"><el-switch v-model="form.enabled" /></el-form-item></div><template v-if="form.type === 'PREFLIGHT'"><el-form-item label="自检项目"><el-checkbox v-model="form.checks.client">客户端心跳</el-checkbox><el-checkbox v-model="form.checks.network">指令响应耗时</el-checkbox><el-checkbox v-model="form.checks.audio">音频设备</el-checkbox><el-checkbox v-model="form.checks.disk">磁盘空间</el-checkbox></el-form-item><div class="ops-form-grid"><el-form-item v-if="form.checks.disk" label="最低磁盘空间（GiB）"><el-input-number v-model="form.checks.diskMin" :min="1" :max="1024"/></el-form-item><el-form-item v-if="form.checks.network" label="响应时间上限（ms）"><el-input-number v-model="form.checks.latencyMax" :min="1" :max="120000"/></el-form-item></div></template><template v-if="form.type === 'PLAY_LISTENING'"><el-form-item label="听力素材"><div class="ops-inline"><el-select v-model="form.assetId" filterable><el-option v-for="asset in audioLibrary" :key="asset.id" :label="asset.name" :value="asset.id" /></el-select><input ref="audioInput" type="file" accept=".wav,audio/wav" hidden @change="uploadAudio" /><el-button :icon="Upload" :loading="uploadingAudio" @click="audioInput.click()">上传 WAV</el-button></div></el-form-item></template><template v-if="form.type === 'SHOW_COUNTDOWN'"><div class="ops-form-grid"><el-form-item label="展示标题"><el-input v-model="form.countdownTitle" maxlength="100" /></el-form-item><el-form-item label="目标日期"><el-date-picker v-model="form.countdownDate" value-format="YYYY-MM-DD" :clearable="false" /></el-form-item><el-form-item label="显示时长（秒）"><el-input-number v-model="form.countdownTtl" :min="10" :max="300" /></el-form-item></div></template><el-form-item label="目标设备"><DevicePicker v-model="selectedDevices" :api="api" :demo-mode="demoMode" :capability="form.type === 'PLAY_BELL' ? (form.wav ? 'PLAY_BELL_WAV' : 'PLAY_BELL') : ['PLAY_LISTENING', 'SHOW_COUNTDOWN'].includes(form.type) ? form.type : undefined" :disabled="busy" hint="离线设备仍可选择；指令有效期内上线才可接收，超过有效期不再执行。" /></el-form-item></el-form><div class="ops-inline"><el-button :disabled="busy || readingBell || uploadingAudio" @click="check">校验并预览后5次</el-button><span v-if="preview.length" class="ops-help">{{ form.zone }}</span></div><p v-for="time in preview" :key="time" class="ops-help">{{ formatInZone(time, form.zone) }}</p><el-alert v-if="error" :title="error" type="error" :closable="false" /><template #footer><el-button @click="editorOpen = false">取消</el-button><el-button type="primary" :loading="busy" :disabled="readingBell || uploadingAudio" @click="save">保存计划</el-button></template></el-dialog>
    <el-dialog v-model="historyOpen" title="执行记录" width="900px"><p class="ops-help">{{ demoMode ? '以下为模拟执行记录，成功/失败按示例设备在线状态生成，不代表设备回执。' : '“已创建指令”表示服务端已落库；设备成功数来自回执。PUBACK不代表动作成功。' }}</p><el-table :data="history" max-height="440"><el-table-column label="计划时间" min-width="170"><template #default="{ row }">{{ formatTimestamp(row.scheduledAt) }}</template></el-table-column><el-table-column label="来源" width="80"><template #default="{ row }">{{ stateLabel(row.source) }}</template></el-table-column><el-table-column label="状态" min-width="130"><template #default="{ row }">{{ demoMode ? '模拟 · ' : '' }}{{ stateLabel(row.state) }}<small v-if="row.errorCode" class="ops-secondary">{{ row.errorCode }}</small></template></el-table-column><el-table-column label="成功 / 失败 / 总数" width="160"><template #default="{ row }">{{ row.successCount }} / {{ row.failedCount }} / {{ row.targetCount }}</template></el-table-column><el-table-column label="关联记录" min-width="210" show-overflow-tooltip><template #default="{ row }"><a v-if="row.preflightRunId" :href="'?preflightRun=' + encodeURIComponent(row.preflightRunId) + '#preflight'">查看自检结果</a><span v-else>{{ row.taskId || '—' }}</span></template></el-table-column></el-table><div class="ops-tab-actions"><el-button :disabled="historyPage === 1" @click="historyPage--; loadHistory().catch(e => error = e.message)">上一页</el-button><el-button :disabled="history.length < 20" @click="historyPage++; loadHistory().catch(e => error = e.message)">下一页</el-button></div></el-dialog>
  </div>
</template>
