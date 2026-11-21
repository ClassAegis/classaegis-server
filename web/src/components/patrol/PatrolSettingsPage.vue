<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Connection, Cpu, Download, Plus, Refresh, Search, Upload, VideoCamera } from '@element-plus/icons-vue'
import PatrolScene from './PatrolScene.vue'
import { demoRooms, downloadFile, watermarkText } from '../../utils/patrol.js'
import { cameraCsvTemplate, parseCameraCsv, validateCamera } from '../../utils/patrol-settings.js'

const props = defineProps({ demoMode: Boolean, canWrite: Boolean, devices: { type: Array, default: () => [] }, settings: { type: Object, required: true }, initialSection: { type: String, default: 'watermark' } })
const writable = computed(() => props.demoMode && props.canWrite)
const rooms = computed(() => props.demoMode ? demoRooms : props.devices)
const section = ref(props.initialSection)
const sections = [['watermark', '画面水印'], ['cameras', '网络摄像头'], ['edge', '边缘服务'], ['recording', '录制策略']]
const watermarkDraft = ref({ ...props.settings.watermark })
const previewText = computed(() => watermarkText(watermarkDraft.value, '演示管理员', '下午巡视'))
const edgeDraft = ref({ ...props.settings.edge })
const recordingDraft = ref({ ...props.settings.recording })
const query = ref(''), stateFilter = ref('')
const filteredCameras = computed(() => props.settings.cameras.filter(camera => (!stateFilter.value || camera.state === stateFilter.value)
  && `${camera.name} ${camera.host} ${roomName(camera.roomId)}`.toLowerCase().includes(query.value.trim().toLowerCase())))
const cameraDialog = ref(false), cameraForm = ref({}), cameraError = ref(''), fileInput = ref(null)
const importDialog = ref(false), importLoading = ref(false), importName = ref(''), importResult = ref({ rows: [], errors: [] })
const testOutcomes = ref({}), testing = ref({})
const timers = new Set()
const stateLabels = { pending: '待检测', success: '模拟可访问', failed: '模拟不可访问' }
const estimatedStorage = computed(() => {
  const bitrate = { '540p': 1, '720p': 2, '1080p': 4 }[props.settings.edge.maxQuality] || 4
  return Math.round(props.settings.cameras.length * bitrate * 3600 * 8 / 8 / 1000 * recordingDraft.value.retention)
})
const capacity = computed(() => Math.min(100, Math.round(estimatedStorage.value / 2000 * 100)))
onBeforeUnmount(() => timers.forEach(clearTimeout))
function requireWrite() {
  if (!props.demoMode) ElMessage.info('巡视设置服务尚未接入，当前为只读预览')
  else if (!props.canWrite) ElMessage.warning('当前账号只有只读权限')
  return writable.value
}
function saveWatermark() {
  if (!requireWrite()) return
  Object.assign(props.settings.watermark, watermarkDraft.value)
  ElMessage.success('已应用演示水印，可到设备巡视查看')
}
function openCamera(camera) {
  if (!requireWrite()) return
  cameraForm.value = { id: '', name: '', roomId: '', host: '', port: 554, stream: '', angle: 'front', credentialRef: '', ...camera }
  cameraError.value = ''; cameraDialog.value = true
}
function saveCamera() {
  if (!requireWrite()) return
  cameraError.value = validateCamera(cameraForm.value, rooms.value, props.settings.cameras)
  if (cameraError.value) return
  const form = cameraForm.value
  const value = { id: form.id || crypto.randomUUID(), name: form.name.trim(), roomId: form.roomId, host: form.host.trim(), port: Number(form.port), stream: form.stream.trim(), angle: form.angle, credentialRef: form.credentialRef.trim(), state: 'pending', checkedAt: null }
  const index = props.settings.cameras.findIndex(camera => camera.id === value.id)
  if (index >= 0) props.settings.cameras.splice(index, 1, value)
  else props.settings.cameras.push(value)
  cameraDialog.value = false
  ElMessage.success('已保存到本次演示会话，尚未检测连接')
}
async function removeCamera(camera) {
  if (!requireWrite()) return
  try {
    await ElMessageBox.confirm(`移除“${camera.name}”的演示配置？`, '移除网络摄像头', { type: 'warning', confirmButtonText: '移除', cancelButtonText: '取消' })
    const index = props.settings.cameras.findIndex(item => item.id === camera.id)
    if (index >= 0) props.settings.cameras.splice(index, 1)
  } catch { /* 用户取消 */ }
}
function testCamera(camera) {
  if (!requireWrite()) return
  testing.value[camera.id] = true
  const outcome = testOutcomes.value[camera.id] || 'success'
  const timer = setTimeout(() => {
    const current = props.settings.cameras.find(item => item === camera)
    if (current) Object.assign(current, { state: outcome, checkedAt: Date.now() })
    delete testing.value[camera.id]; timers.delete(timer)
    ElMessage.info('已完成模拟检测，未连接实际摄像头')
  }, 500)
  timers.add(timer)
}
function downloadTemplate() { downloadFile('classaegis-camera-template.csv', cameraCsvTemplate, 'text/csv;charset=utf-8') }
async function selectFile(event) {
  if (!requireWrite()) return
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  importName.value = file.name; importDialog.value = true; importLoading.value = true
  importResult.value = { rows: [], errors: [] }
  try {
    if (file.size > 1024 * 1024) throw new Error('文件不能超过 1 MB')
    const text = await file.text()
    if (text.includes('\ufffd')) throw new Error('文件不是有效的 UTF-8 编码，请重新导出为 UTF-8 CSV')
    importResult.value = parseCameraCsv(text, rooms.value, props.settings.cameras)
  } catch (error) { importResult.value = { rows: [], errors: [error.message] } }
  finally { importLoading.value = false }
}
function confirmImport() {
  if (!requireWrite() || importLoading.value || importResult.value.errors.length || !importResult.value.rows.length) return
  const rows = importResult.value.rows
  const errors = rows.map(row => validateCamera(row, rooms.value, props.settings.cameras)).filter(Boolean)
  if (errors.length) { importResult.value.errors = errors; return }
  props.settings.cameras.push(...rows.map(row => ({ ...row, id: crypto.randomUUID(), state: 'pending', checkedAt: null })))
  importDialog.value = false
  ElMessage.success(`已导入 ${rows.length} 条演示配置`)
}
function savePolicy(kind) {
  if (!requireWrite()) return
  const draft = kind === 'edge' ? edgeDraft.value : recordingDraft.value
  if (!Number.isInteger(draft.retention) || draft.retention < 1 || draft.retention > (kind === 'edge' ? 365 : 90)) return ElMessage.warning('请填写有效的保留天数')
  Object.assign(props.settings[kind], draft)
  ElMessage.success('已保存到本次演示会话')
}
function roomName(id) { const room = rooms.value.find(item => item.id === id); return room?.name || room?.sn || '未关联教室' }
function timeLabel(value) { return value ? new Date(value).toLocaleTimeString('zh-CN', { hour12: false }) : '尚未检测' }
</script>

<template>
  <div class="patrol-settings-page">
    <div class="page-heading">
      <div><h1>{{ section === 'cameras' ? '摄像头接入' : '巡视设置' }}</h1><p>设置画面标识，管理摄像头与校内录制资源。</p></div>
      <span class="patrol-settings-status"><i :class="{ online: demoMode && settings.edge.connected }" />{{ demoMode ? (settings.edge.connected ? '边缘服务 · 模拟接入' : '边缘服务 · 模拟离线') : '边缘服务尚未接入' }}</span>
    </div>
    <div class="patrol-mode-notice"><span class="patrol-demo-dot" /><span>{{ demoMode ? '交互演示 · 设置只在本次页面会话生效；切换页面保留，刷新后重置。连接检测和容量均为模拟。' : '巡视配置、摄像头和媒体服务尚未接入，当前页面为只读预览。' }}</span></div>
    <nav class="page-tabbar patrol-settings-tabs" aria-label="巡视设置分类">
      <button v-for="[key, name] in sections" :key="key" :class="{ active: section === key }" :aria-current="section === key ? 'page' : undefined" @click="section = key">{{ name }}<span v-if="key === 'cameras'" class="tab-count">{{ settings.cameras.length }}</span></button>
    </nav>

    <section v-if="section === 'watermark'" class="patrol-setting-panel">
      <div class="patrol-setting-head"><div><h2>画面水印</h2><p>用于巡视画面身份标识，应用后可在设备巡视中预览。</p></div><el-tag effect="plain" type="info">{{ demoMode ? '会话内生效' : '服务未接入' }}</el-tag></div>
      <div class="patrol-setting-watermark">
        <el-form label-position="top" :disabled="!writable" @submit.prevent="saveWatermark">
          <el-form-item label="自定义水印文本"><el-input v-model="watermarkDraft.text" maxlength="50" show-word-limit type="textarea" :rows="3" placeholder="输入学校名称或画面使用说明" aria-label="自定义水印文本" /></el-form-item>
          <el-form-item label="附加信息"><el-checkbox v-model="watermarkDraft.identity">巡视人</el-checkbox><el-checkbox v-model="watermarkDraft.timestamp">校园时间</el-checkbox><el-checkbox v-model="watermarkDraft.ip">设备 IP</el-checkbox><el-checkbox v-model="watermarkDraft.plan">巡视计划</el-checkbox></el-form-item>
          <el-form-item label="水印颜色"><div class="patrol-color-field"><el-color-picker v-model="watermarkDraft.color" :clearable="false" :predefine="['#475e73', '#ffffff', '#3478ed', '#f0c36b']" aria-label="水印颜色" /><code>{{ watermarkDraft.color }}</code></div></el-form-item>
          <div class="patrol-setting-buttons"><el-button type="primary" :disabled="!writable" @click="saveWatermark"><el-icon><Check /></el-icon>应用水印</el-button><el-button :disabled="!writable" @click="watermarkDraft = { ...settings.watermark }"><el-icon><Refresh /></el-icon>恢复已应用设置</el-button></div>
        </el-form>
        <div class="patrol-setting-preview"><div><span>水印预览</span><small>教室示意画面</small></div><PatrolScene :room="demoRooms[0]" source="camera" :watermark="previewText" :watermark-color="watermarkDraft.color" /><p>预览随编辑即时更新；IP 与巡视人使用演示身份。</p><div class="patrol-setting-note">示意截图保留水印和策略快照；本地导入媒体保持原样，导出时附清单。真实媒体水印服务未接入。</div></div>
      </div>
    </section>

    <section v-else-if="section === 'cameras'" class="patrol-setting-panel" id="patrol-camera-settings">
      <div class="patrol-setting-head"><div><h2>网络摄像头</h2><p>关联教室和 RTSP 地址。演示只保存凭据引用，不输入真实账号密码；加密存储待服务端接入。</p></div><div class="patrol-setting-buttons"><input ref="fileInput" type="file" accept=".csv,text/csv" hidden :disabled="!writable || importLoading" aria-label="导入摄像头 CSV 文件" @change="selectFile" /><el-button @click="downloadTemplate"><el-icon><Download /></el-icon>下载模板</el-button><el-button :disabled="!writable || importLoading" @click="fileInput?.click()"><el-icon><Upload /></el-icon>导入 CSV</el-button><el-button type="primary" :disabled="!writable" @click="openCamera()"><el-icon><Plus /></el-icon>添加摄像头</el-button></div></div>
      <div class="patrol-camera-toolbar"><el-input v-model="query" clearable placeholder="搜索摄像头、教室或 IP" aria-label="搜索摄像头"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-select v-model="stateFilter" clearable placeholder="全部状态" aria-label="筛选摄像头状态"><el-option v-for="(label, key) in stateLabels" :key="key" :label="label" :value="key" /></el-select><span>共 {{ filteredCameras.length }} 台</span></div>
      <div class="patrol-table-scroll patrol-camera-table"><el-table :data="filteredCameras">
        <el-table-column label="摄像头" min-width="200"><template #default="{ row }"><div class="patrol-camera-name"><el-icon><VideoCamera /></el-icon><div><strong>{{ row.name }}</strong><small>{{ row.host }}:{{ row.port }}</small></div></div></template></el-table-column>
        <el-table-column label="关联教室" min-width="130"><template #default="{ row }">{{ roomName(row.roomId) }}</template></el-table-column>
        <el-table-column label="RTSP 地址" min-width="190" show-overflow-tooltip><template #default="{ row }"><span class="muted-text">{{ row.stream || '未填写' }}</span></template></el-table-column>
        <el-table-column label="检测状态" width="140"><template #default="{ row }"><el-tag :type="row.state === 'success' ? 'success' : row.state === 'failed' ? 'warning' : 'info'" effect="light">{{ testing[row.id] ? '模拟检测中' : stateLabels[row.state] }}</el-tag><small class="patrol-camera-time">{{ timeLabel(row.checkedAt) }}</small></template></el-table-column>
        <el-table-column label="操作" width="205" fixed="right"><template #default="{ row }"><el-button text type="primary" :disabled="!writable || testing[row.id]" @click="testCamera(row)">模拟检测</el-button><el-button text type="primary" :disabled="!writable || testing[row.id]" @click="openCamera(row)">编辑</el-button><el-button text type="danger" :disabled="!writable || testing[row.id]" @click="removeCamera(row)">移除</el-button></template></el-table-column>
        <template #empty><el-empty :description="demoMode ? '暂无摄像头，请添加或导入配置' : '摄像头管理服务尚未接入'" /></template>
      </el-table></div>
      <details v-if="demoMode" class="patrol-test-options"><summary>模拟检测选项</summary><p>选择要演示的结果，不向摄像头发起请求。</p><div v-for="camera in settings.cameras" :key="camera.id"><span>{{ camera.name }}</span><el-select :model-value="testOutcomes[camera.id] || 'success'" :disabled="!writable || testing[camera.id]" size="small" :aria-label="`${camera.name}模拟结果`" @update:model-value="testOutcomes[camera.id] = $event"><el-option label="模拟可访问" value="success" /><el-option label="模拟不可访问" value="failed" /></el-select></div></details>
    </section>

    <section v-else-if="section === 'edge'" class="patrol-setting-panel">
      <div class="patrol-setting-head"><div><h2>边缘服务 AC</h2><p>演示媒体接入、本地存储和备份策略的配置流程。</p></div><el-icon class="patrol-setting-section-icon"><Cpu /></el-icon></div>
      <div class="patrol-policy-layout"><el-form label-position="top" :disabled="!writable" @submit.prevent="savePolicy('edge')">
        <div class="patrol-setting-row"><div><strong>边缘服务接入</strong><small>演示本地边缘服务在线与离线状态。</small></div><el-switch v-model="edgeDraft.connected" aria-label="模拟边缘服务接入" /></div>
        <div class="patrol-setting-row"><div><strong>本地存储</strong><small>配置本地录制文件留存。</small></div><el-switch v-model="edgeDraft.localStorage" :disabled="!edgeDraft.connected" aria-label="边缘本地存储" /></div>
        <div class="patrol-setting-row"><div><strong>双备份</strong><small>演示主存储与备份存储的双副本策略。</small></div><el-switch v-model="edgeDraft.backup" :disabled="!edgeDraft.connected || !edgeDraft.localStorage" aria-label="边缘双备份" /></div>
        <div class="patrol-policy-form-grid"><el-form-item label="本地录制保留"><div class="patrol-number-field"><el-input-number v-model="edgeDraft.retention" :min="1" :max="365" :disabled="!edgeDraft.connected || !edgeDraft.localStorage" controls-position="right" aria-label="本地录制保留天数" /><span>天</span></div></el-form-item><el-form-item label="最大清晰度"><el-select v-model="edgeDraft.maxQuality" :disabled="!edgeDraft.connected" aria-label="最大录制清晰度"><el-option v-for="quality in ['540p', '720p', '1080p']" :key="quality" :label="quality" :value="quality" /></el-select></el-form-item></div>
        <div class="patrol-setting-row"><div><strong>声音采集</strong><small>仅演示策略开关，不访问麦克风。</small></div><el-switch v-model="edgeDraft.audio" :disabled="!edgeDraft.connected" aria-label="边缘声音采集" /></div>
        <div class="patrol-setting-buttons"><el-button type="primary" :disabled="!writable" @click="savePolicy('edge')"><el-icon><Check /></el-icon>保存边缘策略</el-button><el-button :disabled="!writable" @click="edgeDraft = { ...settings.edge }">恢复已保存设置</el-button></div>
      </el-form><aside class="patrol-policy-aside"><el-icon><Connection /></el-icon><h3>{{ demoMode ? '校内边缘节点 · 示例' : '边缘服务尚未接入' }}</h3><p>用于配置流程预览。保存只更新本次演示会话，不安装 AC，不探测存储盘，也不启动后台录制。</p><dl><dt>节点状态</dt><dd>{{ demoMode ? (settings.edge.connected ? '模拟在线' : '模拟离线') : '未接入' }}</dd><dt>本地存储</dt><dd>{{ demoMode ? (settings.edge.connected && settings.edge.localStorage ? '模拟启用' : '模拟停用') : '未接入' }}</dd><dt>备份状态</dt><dd>{{ demoMode ? (settings.edge.connected && settings.edge.localStorage && settings.edge.backup ? '模拟双备份' : '模拟未启用') : '未接入' }}</dd></dl></aside></div>
    </section>

    <section v-else class="patrol-setting-panel">
      <div class="patrol-setting-head"><div><h2>录制策略</h2><p>管理录制来源、保留期限和空间不足时的处理方式。</p></div><el-icon class="patrol-setting-section-icon"><VideoCamera /></el-icon></div>
      <div class="patrol-policy-layout"><el-form label-position="top" :disabled="!writable" @submit.prevent="savePolicy('recording')">
        <el-form-item label="录制来源"><el-select v-model="recordingDraft.source" aria-label="录制来源"><el-option v-for="source in ['巡视画面', '设备事件触发', '自动巡视计划']" :key="source" :label="source" :value="source" /></el-select></el-form-item>
        <el-form-item label="录制保留时长"><div class="patrol-number-field"><el-input-number v-model="recordingDraft.retention" :min="1" :max="90" controls-position="right" aria-label="巡视录制保留天数" /><span>天</span></div></el-form-item>
        <div class="patrol-setting-row"><div><strong>空间不足时自动清理</strong><small>演示清理超出保留期限的录制文件。</small></div><el-switch v-model="recordingDraft.autoDelete" aria-label="自动清理过期录制" /></div>
        <div class="patrol-setting-buttons"><el-button type="primary" :disabled="!writable" @click="savePolicy('recording')"><el-icon><Check /></el-icon>保存录制策略</el-button><el-button :disabled="!writable" @click="recordingDraft = { ...settings.recording }">恢复已保存设置</el-button></div>
      </el-form><aside class="patrol-policy-aside"><span class="patrol-aside-label">示例容量估算</span><h3 v-if="demoMode" class="patrol-capacity-value">{{ estimatedStorage }} <small>GB / 2 TB</small></h3><h3 v-else>尚未读取存储容量</h3><el-progress v-if="demoMode" :percentage="capacity" :show-text="false" :color="capacity > 80 ? '#d98a5e' : '#5c9de8'" /><p>{{ demoMode ? `按 ${settings.cameras.length} 台摄像头、每天 8 小时、已保存的 ${settings.edge.maxQuality} 清晰度和当前保留天数估算。2 TB 为示例容量。` : '存储容量与录制状态将在接入边缘服务后显示。' }}</p><el-alert v-if="demoMode && capacity >= 80" title="预计容量紧张，可减少保留天数或降低清晰度。" type="warning" :closable="false" /><div class="patrol-setting-note">策略保存不触发真实录制、文件删除或媒体上传。</div></aside></div>
    </section>

    <el-dialog v-model="cameraDialog" :title="cameraForm.id ? '编辑网络摄像头' : '添加网络摄像头'" width="560px" class="patrol-form-dialog patrol-settings-form-dialog" destroy-on-close>
      <el-form label-position="top" :disabled="!writable" @submit.prevent="saveCamera"><el-form-item label="摄像头名称" required><el-input v-model="cameraForm.name" maxlength="60" placeholder="例如：一年级 1 班 · 前置" aria-label="摄像头名称" /></el-form-item><el-form-item label="关联教室" required><el-select v-model="cameraForm.roomId" placeholder="选择教室" aria-label="关联摄像头教室"><el-option v-for="room in rooms" :key="room.id" :label="room.name || room.sn" :value="room.id" /></el-select></el-form-item><div class="patrol-camera-address"><el-form-item label="主机或 IP" required><el-input v-model="cameraForm.host" placeholder="192.0.2.21" aria-label="摄像头主机" /></el-form-item><el-form-item label="端口" required><el-input-number v-model="cameraForm.port" :min="1" :max="65535" controls-position="right" aria-label="摄像头端口" /></el-form-item></div><el-form-item label="视角"><el-select v-model="cameraForm.angle"><el-option label="前置" value="front"/><el-option label="后置" value="back"/><el-option label="桌面采集" value="screen"/></el-select></el-form-item><el-form-item label="凭据引用（可选）"><el-input v-model="cameraForm.credentialRef" maxlength="64" placeholder="cam-teaching-a，仅填写标识，不填密码"/></el-form-item><el-form-item label="RTSP 流地址"><el-input v-model="cameraForm.stream" placeholder="rtsp://192.0.2.21/live" aria-label="摄像头流地址" /></el-form-item><el-alert title="只保存凭据引用标识，不保存真实凭据。连接检测为模拟。" type="info" :closable="false" /><el-alert v-if="cameraError" :title="cameraError" type="error" :closable="false" class="patrol-camera-error" /></el-form><template #footer><el-button @click="cameraDialog = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="saveCamera">保存演示配置</el-button></template>
    </el-dialog>
    <el-dialog v-model="importDialog" title="导入摄像头预览" width="760px" class="patrol-settings-form-dialog" destroy-on-close>
      <div v-loading="importLoading"><p class="inspection-hint">{{ importName }} · 仅支持 UTF-8 CSV，每次最多 500 条、1 MB。有错误时整批不导入。</p><el-alert v-if="importResult.errors.length" :title="`${importResult.errors.length} 处错误，请修正后重新选择文件`" type="error" :closable="false" /><ul v-if="importResult.errors.length" class="patrol-import-errors"><li v-for="error in importResult.errors" :key="error">{{ error }}</li></ul><div class="patrol-table-scroll"><el-table :data="importResult.rows" max-height="300"><el-table-column prop="name" label="摄像头" min-width="190" /><el-table-column label="关联教室" min-width="130"><template #default="{ row }">{{ roomName(row.roomId) }}</template></el-table-column><el-table-column prop="host" label="主机" min-width="150" /><el-table-column prop="port" label="端口" width="85" /></el-table></div></div><template #footer><span class="patrol-import-count">{{ importResult.rows.length }} 条格式有效 · 确认后加入会话</span><el-button @click="importDialog = false">取消</el-button><el-button type="primary" :disabled="!writable || importLoading || !!importResult.errors.length || !importResult.rows.length" @click="confirmImport">确认导入</el-button></template>
    </el-dialog>
  </div>
</template>
