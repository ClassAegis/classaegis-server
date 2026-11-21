<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Upload, Search } from '@element-plus/icons-vue'
import DevicePicker from '../campus/DevicePicker.vue'
import DraftNotice from './DraftNotice.vue'
import { copy, createDemoTask, simulateTask, retryDemoTask, validateDraft, validateDelivery } from '../../utils/operations-workspace.js'
import { bytesLabel } from './useOperations.js'
import { formatTimestamp } from '../../utils/datetime.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, workspace: Object, moduleKey: String })
const metadata = {
  files: { title: '文件分发', subtitle: '整理教学资料，设置接收范围与终端保存规则。', library: '文件库', add: '添加文件', task: '分发设置', accept: '', action: '分发' },
  software: { title: '软件批量安装', subtitle: '维护软件版本、安装参数与逐设备安装设置。', library: '软件库', add: '添加软件', task: '安装设置', accept: '.exe,.msi,.deb,.rpm,.zip', action: '安装' },
  upgrades: { title: '客户端升级管理', subtitle: '设置兼容范围、维护窗口与分批升级策略。', library: '升级包', add: '添加升级包', task: '升级设置', accept: '.zip,.tar,.gz,.exe,.msi,.deb,.rpm', action: '升级' },
}
const meta = computed(() => metadata[props.moduleKey]), library = computed(() => props.workspace[props.moduleKey])
const tasks = computed(() => props.workspace.tasks.filter(t => t.kind === props.moduleKey))
const tab = ref('library'), query = ref(''), editorOpen = ref(false), deliveryOpen = ref(false), detailOpen = ref(false), fileInput = ref(null), hashing = ref(false), formError = ref('')
const form = reactive({}), delivery = reactive({}), chosen = ref(null), selected = ref([]), detail = ref(null)
const visible = computed(() => library.value.filter(r => `${r.name} ${r.fileName} ${r.version}`.toLowerCase().includes(query.value.trim().toLowerCase())))
const activeTasks = computed(() => tasks.value.filter(t => t.status === '待模拟').length)
let fileGeneration = 0
function edit(row) {
  fileGeneration++; hashing.value = false; formError.value = ''
  Object.keys(form).forEach(k => delete form[k])
  Object.assign(form, row ? copy(row) : { id: '', name: '', fileName: '', size: 0, sha256: '', version: '', platform: 'Windows', architecture: 'x64', silent: false, args: '', successCodes: '0,3010', timeout: 30, restart: 'never', component: 'Core', minVersion: '0.1.0', signature: '', notes: '' })
  editorOpen.value = true
}
async function chooseFile(event) {
  const file = event.target.files?.[0]; event.target.value = ''; if (!file) return
  const generation = ++fileGeneration; formError.value = ''; form.sha256 = ''; hashing.value = false
  if (!file.size || file.size > 256 * 1048576) { formError.value = '演示选择单个非空文件，最大256MiB；文件仅在本地计算摘要。'; form.fileName = ''; form.size = 0; return }
  const accept = meta.value.accept.split(',').filter(Boolean)
  if (accept.length && !accept.some(ext => file.name.toLowerCase().endsWith(ext))) { formError.value = `请选择 ${meta.value.accept} 格式`; return }
  form.fileName = file.name; form.size = file.size; form.example = false; if (!form.name) form.name = file.name
  hashing.value = true
  try { const buffer = await file.arrayBuffer(); const hash = await crypto.subtle.digest('SHA-256', buffer); if (generation === fileGeneration) form.sha256 = Array.from(new Uint8Array(hash), b => b.toString(16).padStart(2, '0')).join('') }
  catch { if (generation === fileGeneration) formError.value = '浏览器无法计算摘要，请使用localhost或HTTPS访问' }
  finally { if (generation === fileGeneration) hashing.value = false }
}
function save() {
  if (!props.canWrite || hashing.value) return
  formError.value = validateDraft(props.moduleKey, form)
  if (props.moduleKey === 'software' && !/^-?\d+(\s*,\s*-?\d+)*$/.test(form.successCodes)) formError.value = '成功退出码请用逗号分隔整数'
  if (formError.value) return
  const row = library.value.find(r => r.id === form.id), value = { ...copy(form), id: form.id || crypto.randomUUID(), updatedAt: Date.now() }
  if (row) Object.assign(row, value); else library.value.unshift(value)
  editorOpen.value = false; ElMessage.success('设置已保存在本次会话，文件未上传')
}
async function remove(row) {
  try { await ElMessageBox.confirm(`移除“${row.name}”？已创建的演示任务仍保留其参数快照。`, '移除素材') } catch { return }
  if (props.canWrite) library.value.splice(library.value.indexOf(row), 1)
}
function configure(row) {
  chosen.value = row; selected.value = []; formError.value = ''
  Object.assign(delivery, { destination: 'D:\\教学资料', overwrite: 'skip', timing: props.moduleKey === 'upgrades' ? 'window' : 'now', start: '18:00', end: '20:00', bandwidth: 10, concurrency: 5, batchSize: 5, pauseOnFailure: true, verify: true, recovery: 'pause', offline: 'wait', validHours: 24 })
  Object.assign(delivery, { shutdownAfterUpgrade: false, preventDowngrade: true })
  if (row.deliveryDraft) { Object.assign(delivery, copy(row.deliveryDraft)); selected.value = row.deliveryDraft.deviceIds.map(id => ({ id, name: props.workspace.assets.find(a => a.id === id)?.name || id })) }
  deliveryOpen.value = true
}
function createTask() {
  if (!props.canWrite || !props.demoMode) return
  const settings = { ...copy(delivery), deviceIds: selected.value.map(d => d.id) }
  formError.value = validateDelivery(props.moduleKey, settings); if (formError.value) return
  try { props.workspace.tasks.unshift(createDemoTask(props.moduleKey, chosen.value, settings, props.workspace.assets)); deliveryOpen.value = false; tab.value = 'tasks'; ElMessage.success('已创建演示任务；请手动模拟结果，不会实际执行') } catch(e) { formError.value = e.message }
}
function show(row) { detail.value = row; detailOpen.value = true }
function simulate() { if (props.canWrite && props.demoMode) simulateTask(detail.value, props.workspace.assets) }
function retry() { if (props.canWrite && props.demoMode) retryDemoTask(detail.value) }
function saveSettings() {
  formError.value = validateDelivery(props.moduleKey, { ...delivery, deviceIds: selected.value.map(d => d.id) }); if (formError.value || !props.canWrite) return
  chosen.value.deliveryDraft = { ...copy(delivery), deviceIds: selected.value.map(d => d.id) }; deliveryOpen.value = false; ElMessage.success('已保留本次会话设置草稿，尚未下发')
}
</script>

<template>
  <div class="ops-page">
    <header class="page-heading"><div><h1>{{ meta.title }}</h1><p>{{ meta.subtitle }}</p></div><el-button type="primary" :disabled="!canWrite" @click="edit()"><el-icon><Plus /></el-icon>{{ meta.add }}</el-button></header>
    <DraftNotice :demo-mode="demoMode" />
    <div class="ops-metrics"><div><span>{{ meta.library }}</span><strong>{{ library.length }} <small>个</small></strong></div><div><span>演示任务</span><strong>{{ tasks.length }} <small>项</small></strong></div><div><span>待模拟</span><strong>{{ activeTasks }} <small>项</small></strong></div></div>
    <el-tabs v-model="tab"><el-tab-pane :label="meta.library" name="library" /><el-tab-pane label="演示任务与结果" name="tasks" /></el-tabs>
    <section v-if="tab === 'library'" class="ops-panel">
      <div class="ops-toolbar"><el-input v-model="query" clearable placeholder="搜索名称、文件或版本"><template #prefix><el-icon><Search /></el-icon></template></el-input><span class="ops-spacer" /><p>文件仅计算本地摘要，内容不会上传。</p></div>
      <el-table :data="visible" empty-text="暂无素材，点击右上角添加并设置参数">
        <el-table-column label="名称 / 文件" min-width="220"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ row.fileName }} <span v-if="row.example">· 示例元数据</span></small></template></el-table-column>
        <el-table-column v-if="moduleKey !== 'files'" prop="version" label="版本" min-width="100" />
        <el-table-column v-if="moduleKey !== 'files'" label="适用终端" min-width="145"><template #default="{ row }">{{ row.platform }} · {{ row.architecture }}</template></el-table-column>
        <el-table-column label="大小" width="100"><template #default="{ row }">{{ bytesLabel(row.size) }}</template></el-table-column>
        <el-table-column label="校验摘要" min-width="140"><template #default="{ row }"><span :title="row.sha256" class="ops-mono">{{ row.sha256.slice(0, 12) }}…</span><small class="ops-secondary">{{ row.example ? '示例值' : '本地 SHA-256' }}</small></template></el-table-column>
        <el-table-column label="操作" width="220"><template #default="{ row }"><el-button link type="primary" :disabled="!canWrite" @click="configure(row)">{{ meta.task }}</el-button><el-button link :disabled="!canWrite" @click="edit(row)">编辑</el-button><el-button link type="danger" :disabled="!canWrite" @click="remove(row)">移除</el-button></template></el-table-column>
      </el-table>
    </section>
    <section v-else class="ops-panel"><el-table :data="tasks" empty-text="暂无演示任务，在素材操作中选择目标设备并创建">
      <el-table-column label="任务" min-width="200"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ row.version || meta.action }} · {{ formatTimestamp(row.createdAt) }}</small></template></el-table-column>
      <el-table-column label="目标设备" width="110"><template #default="{ row }">{{ row.targets.length }} 台</template></el-table-column>
      <el-table-column label="演示进度" min-width="180"><template #default="{ row }"><el-progress :percentage="Math.round(row.targets.filter(t => t.state === '演示完成').length / row.targets.length * 100)" :stroke-width="5" /></template></el-table-column>
      <el-table-column prop="status" label="状态" width="120" /><el-table-column label="操作" width="130"><template #default="{ row }"><el-button link type="primary" @click="show(row)">详情与模拟</el-button></template></el-table-column>
    </el-table></section>
    <el-dialog v-model="editorOpen" destroy-on-close :title="form.id ? '编辑' + meta.library : meta.add" width="680px" :close-on-click-modal="false">
      <el-form label-position="top"><div class="ops-file-select"><el-button :loading="hashing" @click="fileInput.click()"><el-icon><Upload /></el-icon>选择本地文件</el-button><span>{{ form.fileName || '尚未选择文件' }}</span><input ref="fileInput" type="file" :accept="meta.accept" hidden @change="chooseFile" /></div><p class="ops-help">仅保存文件元数据，最大256MiB；不会保留文件内容。{{ form.example ? '当前为示例元数据，摘要非真实文件校验。' : '' }}</p>
        <el-form-item label="名称"><el-input v-model="form.name" maxlength="80" /></el-form-item>
        <div v-if="moduleKey !== 'files'" class="ops-form-grid"><el-form-item label="版本号"><el-input v-model="form.version" maxlength="40" placeholder="例如 0.2.0" /></el-form-item><el-form-item label="适用终端系统"><el-select v-model="form.platform"><el-option label="Windows" value="Windows" /><el-option label="Linux" value="Linux" /></el-select></el-form-item><el-form-item label="处理器架构"><el-select v-model="form.architecture"><el-option v-for="v in ['x64','arm64']" :key="v" :value="v" :label="v" /></el-select></el-form-item><el-form-item v-if="moduleKey === 'upgrades'" label="升级组件"><el-select v-model="form.component"><el-option v-for="v in ['Core','Ability']" :key="v" :value="v" :label="v" /></el-select></el-form-item></div>
        <template v-if="moduleKey === 'software'"><el-form-item label="静默安装"><el-switch v-model="form.silent" /><span class="ops-field-note">仅填写安装包实际支持的参数</span></el-form-item><el-form-item label="安装参数"><el-input v-model="form.args" maxlength="500" placeholder="参数由软件供应方提供，不自动推断" /></el-form-item><div class="ops-form-grid"><el-form-item label="成功退出码"><el-input v-model="form.successCodes" /></el-form-item><el-form-item label="超时（分钟）"><el-input-number v-model="form.timeout" :min="1" :max="180" /></el-form-item><el-form-item label="重启行为"><el-select v-model="form.restart"><el-option label="不自动重启" value="never" /><el-option label="提示用户后重启" value="prompt" /></el-select></el-form-item></div></template>
        <template v-if="moduleKey === 'upgrades'"><div class="ops-form-grid"><el-form-item label="最低兼容版本"><el-input v-model="form.minVersion" maxlength="40" /></el-form-item><el-form-item label="签名公钥标识"><el-input v-model="form.signature" maxlength="100" placeholder="如 campus-release-key-01" /></el-form-item></div><p class="ops-help">公钥标识为设置草稿，当前页面没有验签或兼容性检测能力，不声明终端支持升级。</p></template>
        <el-form-item label="SHA-256"><el-input :model-value="form.sha256" readonly placeholder="选择文件后自动计算" /></el-form-item><el-form-item label="备注"><el-input v-model="form.notes" type="textarea" maxlength="500" /></el-form-item>
      </el-form><el-alert v-if="formError" :title="formError" type="error" :closable="false" /><template #footer><el-button @click="editorOpen = false">取消</el-button><el-button type="primary" :disabled="hashing || !canWrite" @click="save">保存设置</el-button></template>
    </el-dialog>
    <el-dialog v-model="deliveryOpen" destroy-on-close :title="meta.task + ' · ' + (chosen?.name || '')" width="740px" :close-on-click-modal="false">
      <el-form label-position="top"><div class="ops-form-grid">
        <template v-if="moduleKey === 'files'"><el-form-item label="终端保存目录"><el-input v-model="delivery.destination" placeholder="如 D:\教学资料 或 /srv/materials" /></el-form-item><el-form-item label="同名文件处理"><el-select v-model="delivery.overwrite"><el-option label="跳过" value="skip" /><el-option label="保留两个版本" value="rename" /><el-option label="覆盖" value="replace" /></el-select></el-form-item></template>
        <el-form-item label="执行时段"><el-select v-model="delivery.timing"><el-option label="立即（演示）" value="now" /><el-option label="维护窗口" value="window" /></el-select></el-form-item><el-form-item label="有效期（小时）"><el-input-number v-model="delivery.validHours" :min="1" :max="168" /></el-form-item>
        <template v-if="delivery.timing === 'window'"><el-form-item label="窗口开始 · 校园时间"><el-time-picker v-model="delivery.start" value-format="HH:mm" format="HH:mm" :clearable="false" /></el-form-item><el-form-item label="窗口结束 · 可跨午夜"><el-time-picker v-model="delivery.end" value-format="HH:mm" format="HH:mm" :clearable="false" /></el-form-item></template>
        <el-form-item label="单设备限速（MB/s）"><el-input-number v-model="delivery.bandwidth" :min="1" :max="100" /></el-form-item><el-form-item :label="moduleKey === 'upgrades' ? '每批设备数' : '同时处理设备数'"><el-input-number v-if="moduleKey === 'upgrades'" v-model="delivery.batchSize" :min="1" :max="100" /><el-input-number v-else v-model="delivery.concurrency" :min="1" :max="50" /></el-form-item>
        <el-form-item label="离线设备"><el-select v-model="delivery.offline"><el-option label="有效期内等待上线" value="wait" /><el-option label="跳过并记录原因" value="skip" /></el-select></el-form-item><el-form-item label="传输后摘要校验"><el-switch v-model="delivery.verify" disabled /><span class="ops-field-note">必须校验</span></el-form-item>
        <template v-if="moduleKey === 'upgrades'"><el-form-item label="失败后暂停后续批次"><el-switch v-model="delivery.pauseOnFailure" /></el-form-item><el-form-item label="失败恢复策略"><el-select v-model="delivery.recovery"><el-option label="暂停并人工处理" value="pause" /><el-option label="请求恢复上一版（需升级器支持）" value="rollback" /></el-select></el-form-item>
          <el-form-item label="升级成功后关机（草稿）"><el-switch v-model="delivery.shutdownAfterUpgrade" /></el-form-item>
          <el-form-item label="禁止旧版覆盖（草稿）"><el-switch v-model="delivery.preventDowngrade" /></el-form-item>
        </template>
      </div><el-form-item label="目标设备"><DevicePicker v-model="selected" :api="api" :demo-mode="demoMode" hint="此处只设置目标范围，当前不会传输文件或执行安装升级。" /></el-form-item></el-form>
      <p class="ops-help">时区：Asia/Shanghai。{{ demoMode ? '模拟由手动点击推进，不会等待真实窗口；离线等待、限速、校验与恢复规则尚未执行。' : '保存后为本次会话草稿，不会上传或下发任务。' }}</p>
      <el-alert v-if="formError" :title="formError" type="error" :closable="false" /><template #footer><el-button @click="deliveryOpen = false">取消</el-button><el-button :disabled="!canWrite" @click="saveSettings">保存设置草稿</el-button><el-button v-if="demoMode" type="primary" :disabled="!canWrite" @click="createTask">创建演示任务</el-button></template>
    </el-dialog>
    <el-dialog v-model="detailOpen" title="逐设备结果 · 演示" width="780px">
      <template v-if="detail"><div class="ops-toolbar"><strong>{{ detail.name }} · {{ detail.status }}</strong><span class="ops-spacer" /><el-button :disabled="!canWrite || !['待模拟','有失败'].includes(detail.status) || (detail.settings.pauseOnFailure && detail.targets.some(t => t.state === '演示失败'))" @click="simulate">模拟{{ moduleKey === 'upgrades' ? '下一批' : '结果' }}</el-button><el-button :disabled="!canWrite || detail.status === '已取消' || !detail.targets.some(t => t.state === '演示失败')" @click="retry">重试失败设备</el-button><el-button :disabled="!canWrite || ['演示完成','已取消'].includes(detail.status)" @click="detail.status = '已取消'; detail.targets.filter(t => t.state === '待模拟').forEach(t => t.state = '已取消')">取消剩余</el-button></div>
      <p class="ops-help">仅模拟在线设备成功、离线设备失败，不执行摘要校验、安装、验签或回滚。已成功设备不会参与失败重试。</p>
      <el-table :data="detail.targets"><el-table-column prop="name" label="设备" min-width="150" /><el-table-column prop="state" label="演示状态" width="110" /><el-table-column label="进度" width="130"><template #default="{ row }"><el-progress :percentage="row.progress" :stroke-width="5" /></template></el-table-column><el-table-column prop="attempts" label="尝试" width="65" /><el-table-column prop="reason" label="失败原因" min-width="180" /></el-table>
      <details class="ops-config-details"><summary>查看本次任务设置快照</summary><pre>{{ JSON.stringify(detail.settings, null, 2) }}</pre></details></template>
    </el-dialog>
  </div>
</template>
