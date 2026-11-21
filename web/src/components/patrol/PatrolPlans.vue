<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Clock } from '@element-plus/icons-vue'
import { campusTime, nextPatrolOccurrences, previewPatrolRun, simulatePatrolRun, validateSessionPlan } from '../../utils/patrol-session.js'
const props = defineProps({ demoMode: Boolean, canWrite: Boolean, rooms: Array, session: { type: Object, required: true }, settings: { type: Object, required: true } })
const emit = defineEmits(['open-settings', 'open-records'])
const writable = computed(() => props.demoMode && props.canWrite)
const days = ['一', '二', '三', '四', '五', '六', '日']
const query = ref(''), status = ref('all'), previewId = ref(''), requestId = ref(''), runError = ref(''), result = ref(null), running = ref(false)
const filtered = computed(() => props.session.plans.filter(plan => plan.name.includes(query.value.trim()) && (status.value === 'all' || plan.enabled === (status.value === 'enabled'))))
const previewPlan = computed(() => props.session.plans.find(plan => plan.id === previewId.value))
const checks = computed(() => previewPlan.value ? previewPatrolRun(previewPlan.value, props.rooms, props.settings) : [])
const ready = computed(() => checks.value.filter(row => row.ready).length)
const occurrences = computed(() => previewPlan.value ? nextPatrolOccurrences(previewPlan.value) : [])
const lastRun = plan => props.session.runs.find(run => run.planId === plan.id)
const open = ref(false), error = ref('')
const form = reactive({ id: '', name: '', roomIds: [], days: [], start: '', end: '', source: 'camera' })
function edit(plan) {
  if (!writable.value) return
  Object.assign(form, plan ? { ...plan, roomIds: [...plan.roomIds], days: [...plan.days] } : { id: '', name: '', roomIds: [], days: [1, 2, 3, 4, 5], start: '08:30', end: '09:10', source: 'camera' })
  error.value = ''; open.value = true
}
function save() {
  if (!writable.value) return
  error.value = validateSessionPlan(form, props.rooms, props.session.plans)
  if (error.value) return
  if (!form.id && props.session.plans.length >= 100) { error.value = '演示会话最多保存 100 个计划'; return }
  const value = { ...form, name: form.name.trim(), days: [...form.days], roomIds: [...form.roomIds] }
  const index = props.session.plans.findIndex(plan => plan.id === form.id)
  if (index >= 0) props.session.plans[index] = { ...value, enabled: props.session.plans[index].enabled }
  else props.session.plans.push({ ...value, id: crypto.randomUUID(), enabled: false })
  open.value = false; ElMessage.success('已保存演示计划，未启动定时录制')
}
function toggle(plan, enabled) {
  if (!writable.value) return
  const error = enabled ? validateSessionPlan(plan, props.rooms, props.session.plans) : ''
  if (error) { ElMessage.error(error); return }
  plan.enabled = enabled
}
function copy(plan) {
  if (!writable.value) return
  edit({ ...plan, id: '', name: `${plan.name.slice(0, 32)} · 副本`, enabled: false })
}
async function remove(plan) {
  if (!writable.value || plan.enabled) return
  try {
    await ElMessageBox.confirm(`删除演示计划“${plan.name}”？已产生的记录与执行历史会保留。`, '删除计划', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
    props.session.plans = props.session.plans.filter(row => row.id !== plan.id)
  } catch { /* 用户取消 */ }
}
function preview(plan) { previewId.value = plan.id; requestId.value = crypto.randomUUID(); runError.value = ''; result.value = null }
function execute() {
  if (!writable.value || running.value || result.value || !previewPlan.value) return
  running.value = true
  try {
    const response = simulatePatrolRun(props.session, previewPlan.value.id, props.rooms, props.settings, { demoMode: props.demoMode, canWrite: props.canWrite, requestId: requestId.value })
    runError.value = response.error || ''
    if (response.run) { result.value = response.run; ElMessage.success('已生成一次模拟执行结果；未生成视频') }
  } finally { running.value = false }
}
function openSettings(section) { previewId.value = ''; emit('open-settings', section) }
function viewRecords(planId) { previewId.value = ''; result.value = null; emit('open-records', planId) }
</script>

<template>
  <section class="patrol-plans">
    <div class="patrol-section-title"><div><h2>自动巡视计划</h2><p>安排巡视时段，检查画面与存储条件，集中查看计划结果。</p></div><el-button type="primary" :disabled="!writable" @click="edit()"><el-icon><Plus /></el-icon>新建巡视计划</el-button></div>
    <div class="patrol-plan-notice"><el-icon><Clock /></el-icon><div><strong>{{ demoMode ? '计划与执行流程演示' : '定时巡视服务未接入' }}</strong><p>启用只保存演示状态，不会在指定时间自动运行。“模拟执行”立即生成一次检查结果，跳过离线或不满足条件的教室，不生成视频。</p></div><el-button text type="primary" @click="emit('open-settings', 'edge')">边缘服务设置 →</el-button></div>
    <div class="patrol-plan-toolbar"><el-input v-model="query" clearable placeholder="搜索巡视计划" aria-label="搜索巡视计划"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-select v-model="status" aria-label="巡视计划状态"><el-option label="全部状态" value="all" /><el-option label="已模拟启用" value="enabled" /><el-option label="未启用" value="disabled" /></el-select><small>{{ filtered.length }} 个计划 · {{ session.runs.length }} 次模拟执行</small></div>
    <div class="patrol-table-scroll"><el-table :data="filtered" class="patrol-plan-table"><el-table-column label="计划名称" min-width="170"><template #default="{ row }"><strong class="patrol-plan-name">{{ row.name }}</strong><small class="patrol-plan-secondary">{{ row.roomIds.length }} 间教室 · {{ row.source === 'camera' ? '摄像头' : '设备画面' }}</small></template></el-table-column><el-table-column label="执行时段" min-width="180"><template #default="{ row }"><div>{{ row.start }} — {{ row.end }}</div><small class="patrol-plan-secondary">每周{{ [...row.days].sort().map(day => days[day - 1]).join('、') }}</small></template></el-table-column><el-table-column label="最近模拟结果" min-width="170"><template #default="{ row }"><template v-if="lastRun(row)"><div>模拟完成 {{ lastRun(row).success }} · 跳过 {{ lastRun(row).skipped }}</div><small class="patrol-plan-secondary">{{ campusTime(lastRun(row).at) }}</small></template><span v-else class="inspection-hint">尚未模拟执行</span></template></el-table-column><el-table-column label="模拟状态" width="110"><template #default="{ row }"><el-switch :model-value="row.enabled" :disabled="!writable" :aria-label="`启停${row.name}`" @update:model-value="toggle(row, $event)" /><small>{{ row.enabled ? '已模拟启用' : '未启用' }}</small></template></el-table-column><el-table-column label="操作" min-width="275"><template #default="{ row }"><el-button text type="primary" @click="preview(row)">执行预览</el-button><el-button text type="primary" @click="viewRecords(row.id)">记录</el-button><el-button text :disabled="!writable" @click="edit(row)">编辑</el-button><el-button text :disabled="!writable" @click="copy(row)">复制</el-button><el-button text type="danger" :disabled="!writable || row.enabled" :title="row.enabled ? '请先停用计划' : ''" @click="remove(row)">删除</el-button></template></el-table-column><template #empty><el-empty :description="demoMode ? '暂无匹配的巡视计划' : '计划服务尚未接入'" /></template></el-table></div>
    <div v-if="session.runs.length" class="patrol-run-history"><h3>最近模拟执行 <small>保留最近 100 次，删除计划不会删除历史</small></h3><div v-for="run in session.runs.slice(0, 5)" :key="run.id"><div><strong>{{ run.planName }}</strong><small>{{ campusTime(run.at) }}</small></div><span>模拟完成 {{ run.success }} · 跳过 {{ run.skipped }}</span><el-button text type="primary" @click="result = run; previewId = run.planId">详情</el-button><el-button text @click="viewRecords(run.planId)">查看记录</el-button></div></div>
  </section>
  <el-dialog v-model="open" :title="form.id ? '编辑巡视计划' : '新建巡视计划'" width="600px" class="patrol-form-dialog">
    <el-form label-position="top" @submit.prevent="save"><el-form-item label="计划名称" required><el-input v-model="form.name" maxlength="40" placeholder="例如：课堂常态巡视" aria-label="巡视计划名称" /></el-form-item><el-form-item label="巡视教室" required><el-select v-model="form.roomIds" multiple filterable collapse-tags collapse-tags-tooltip placeholder="选择教室" aria-label="计划巡视教室"><el-option v-for="room in rooms" :key="room.id" :value="room.id" :label="room.name || room.sn" /></el-select></el-form-item><el-form-item label="执行日" required><el-checkbox-group v-model="form.days"><el-checkbox v-for="(day, index) in days" :key="index" :value="index + 1">周{{ day }}</el-checkbox></el-checkbox-group></el-form-item><el-form-item label="录制时间" required><div class="patrol-time-range"><el-input v-model="form.start" type="time" aria-label="计划开始时间" /><span>至</span><el-input v-model="form.end" type="time" aria-label="计划结束时间" /></div></el-form-item><el-form-item label="画面来源"><el-radio-group v-model="form.source"><el-radio value="camera">摄像头</el-radio><el-radio value="screen">设备画面</el-radio></el-radio-group></el-form-item><el-alert v-if="error" :title="error" type="error" :closable="false" /><p class="inspection-hint">会话内跨页保留；刷新或退出登录重置。计划不会触发后台任务。</p></el-form>
    <template #footer><el-button @click="open = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="save">保存演示计划</el-button></template>
  </el-dialog>
  <el-dialog :model-value="!!previewId || !!result" :title="result ? '模拟执行结果' : '巡视计划执行预览'" width="760px" class="patrol-form-dialog" @close="previewId = ''; result = null">
    <template v-if="result"><div class="patrol-run-summary"><strong>{{ result.planName }}</strong><span>模拟完成 {{ result.success }} · 跳过 {{ result.skipped }}</span><small>{{ campusTime(result.at) }} · {{ result.source === 'camera' ? '摄像头' : '设备画面' }} · {{ result.quality }} · 保留 {{ result.retention }} 天</small></div><p class="inspection-hint">本次结果是模拟快照，不会随设置变化；时段 {{ result.start }}—{{ result.end }}，未生成视频。</p><p class="patrol-run-watermark">水印：{{ result.watermark || '未设置' }}</p></template>
    <template v-else-if="previewPlan"><div class="patrol-run-summary"><strong>{{ previewPlan.name }}</strong><span>可模拟 {{ ready }} 间 · 将跳过 {{ checks.length - ready }} 间</span><small>按校园时间（Asia/Shanghai）预览，不代表后台已安排任务</small></div><div class="patrol-occurrences"><span>接下来可安排的时段</span><small v-for="at in occurrences" :key="at">{{ campusTime(at) }} — {{ previewPlan.end }}</small></div><p class="inspection-hint">{{ settings.edge.maxQuality }} · 录制保留 {{ settings.recording.retention }} 天 · {{ settings.edge.connected ? '边缘节点模拟在线' : '边缘节点未模拟接入' }}{{ !previewPlan.enabled ? ' · 请先启用计划' : '' }}</p></template>
    <div class="patrol-table-scroll"><el-table :data="result ? result.targets : checks" max-height="300"><el-table-column prop="roomName" label="教室" min-width="130" /><el-table-column label="检查结果" min-width="230"><template #default="{ row }"><el-tag size="small" :type="row.ready ? 'success' : 'warning'" effect="plain">{{ row.ready ? (result ? '模拟完成' : '可模拟') : row.reason }}</el-tag></template></el-table-column><el-table-column v-if="!result" label="处理" width="110"><template #default="{ row }"><el-button v-if="row.action" text type="primary" @click="openSettings(row.action)">前往设置</el-button></template></el-table-column></el-table></div><el-alert v-if="runError" :title="runError" type="error" :closable="false" /><p class="inspection-hint">仅演示一次结果汇总，设备离线按跳过记录，不会伪造视频或修改设备状态。</p>
    <template #footer><el-button @click="previewId = ''; result = null">关闭</el-button><el-button v-if="result" type="primary" @click="viewRecords(result.planId)">查看计划记录</el-button><el-button v-else type="primary" :disabled="!writable || !previewPlan?.enabled || !ready || running" @click="execute">模拟执行一次</el-button></template>
  </el-dialog>
</template>
