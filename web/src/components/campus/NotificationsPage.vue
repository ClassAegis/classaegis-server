<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Bell, DocumentCopy, Monitor, CircleCheck, Search } from '@element-plus/icons-vue'
import PageMetrics from '../PageMetrics.vue'
import DevicePicker from './DevicePicker.vue'
import CampusPager from './CampusPager.vue'
import { campusGet, useCampusLoader } from './useCampus.js'
import { errorMessage, label, modeLabel, normalize, notificationModes, parseObject, tone, validateNotification } from '../../utils/campus.js'
import { formatTimestamp } from '../../utils/datetime.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, userKey: String })
const tab = ref('records'), rows = ref([]), templates = ref([]), offset = ref(0), query = ref('')
const compose = ref(false), devices = ref([]), sending = ref(false), submitError = ref(''), quietRequired = ref(false)
const detail = ref(null), detailOpen = ref(false), detailLoading = ref(false), detailError = ref('')
const templateOpen = ref(false), templateBusy = ref(false), templateError = ref('')
const editingTemplate = reactive({ id: '', name: '', revision: 0 })
const blank = () => ({ title: '', body: '', priority: 'NORMAL', mode: 'normal', ttlSeconds: 30, expiresMinutes: 60 })
const form = reactive(blank()), templateContent = reactive(blank())
const storageKey = `classaegis_notification_pending:${props.userKey}`
const pending = ref(readPending())
function readPending() { try { return JSON.parse(sessionStorage.getItem(storageKey) || 'null') } catch { return null } }
function savePending(value) { pending.value = value; if (value) sessionStorage.setItem(storageKey, JSON.stringify(value)); else sessionStorage.removeItem(storageKey) }
const writable = computed(() => props.canWrite && !props.demoMode)
const visibleRows = computed(() => rows.value.filter(row => row.title.toLowerCase().includes(query.value.trim().toLowerCase())))
const counts = computed(() => ({ targets: rows.value.reduce((n, row) => n + Number(row.targetCount || 0), 0), acknowledged: rows.value.reduce((n, row) => n + Number(row.acknowledgedCount || 0), 0) }))
const { loading, error, updatedAt, refresh } = useCampusLoader(async () => {
  const [records, saved] = await Promise.all([campusGet(props, `/notifications?offset=${offset.value}&limit=20`), campusGet(props, '/notification-templates')])
  rows.value = records || []; templates.value = (saved || []).map(row => ({ ...row, content: parseObject(row.content) }))
  if (detailOpen.value && detail.value) await loadDetail(detail.value.notification.id)
})
defineExpose({ refresh })
function page(value) { offset.value = value; refresh() }
function openComposer(content) {
  submitError.value = ''; quietRequired.value = false
  if (pending.value) {
    Object.assign(form, pending.value)
    form.expiresMinutes = Math.max(1, Math.ceil((pending.value.expiresAt - Date.now()) / 60000))
    devices.value = pending.value.deviceIds.map(id => ({ id, name: id }))
  } else { Object.assign(form, blank(), content || {}); devices.value = [] }
  compose.value = true
}
function contentPayload(source) { return { title: source.title, body: source.body, priority: source.priority, mode: source.mode, ttlSeconds: source.ttlSeconds } }
async function send(override = false) {
  if (!writable.value || sending.value) return
  submitError.value = ''
  try {
    if (!pending.value) {
      validateNotification(form, devices.value.map(d => d.id))
      savePending({ requestId: crypto.randomUUID(), deviceIds: devices.value.map(d => d.id), ...contentPayload(form), expiresAt: Date.now() + form.expiresMinutes * 60000, confirmQuietHours: false })
    }
    if (override) {
      await ElMessageBox.confirm('将覆盖目标设备当前静默策略，继续发送这条通知？', '静默时段确认', { confirmButtonText: '确认覆盖并发送', cancelButtonText: '取消', type: 'warning' })
      savePending({ ...pending.value, confirmQuietHours: true })
    }
    sending.value = true
    const result = normalize(await props.api('/api/v1/notifications', { method: 'POST', body: JSON.stringify(pending.value) }))
    savePending(null); compose.value = false; offset.value = 0
    ElMessage.success('通知已入队，可在详情查看逐设备回执')
    await refresh(); if (result?.notification) { detail.value = result; detailOpen.value = true }
  } catch (reason) {
    if (reason === 'cancel' || reason === 'close') return
    quietRequired.value = reason.code === 'E_QUIET_HOURS'
    submitError.value = errorMessage(reason)
    if (reason.status >= 400 && reason.status < 500 && ![408, 409, 429].includes(reason.status)) savePending(null)
  } finally { sending.value = false }
}
async function resetDraft() {
  if (pending.value) {
    try { await ElMessageBox.confirm('上次请求可能已被服务端接收。请先在通知记录核对，再开始新的发送；新的草稿会使用新的请求标识。', '开始新草稿', { confirmButtonText: '已核对，开始新草稿', cancelButtonText: '保留原请求' }) } catch { return }
  }
  savePending(null); Object.assign(form, blank()); devices.value = []; quietRequired.value = false; submitError.value = ''
}
async function loadDetail(id) {
  try { detail.value = await campusGet(props, `/notifications/${id}`); detailError.value = '' }
  catch (reason) { detailError.value = reason.message }
}
async function openDetail(row) { detail.value = null; detailOpen.value = true; detailLoading.value = true; await loadDetail(row.id); detailLoading.value = false }
function eventDevice(event) { const target = detail.value?.deliveries.find(row => row.targetId === event.targetId); return target?.name || target?.sn || event.targetId }
function openTemplate(row) {
  Object.assign(editingTemplate, row ? { id: row.id, name: row.name, revision: row.revision } : { id: crypto.randomUUID(), name: '', revision: 0 })
  Object.assign(templateContent, blank(), row?.content || {}); templateError.value = ''; templateOpen.value = true
}
async function saveTemplate() {
  if (!writable.value || templateBusy.value) return
  try {
    if (!editingTemplate.name.trim() || [...editingTemplate.name].length > 128) throw new Error('模板名称需为 1～128 个字符')
    validateNotification(templateContent, ['template-validation'])
    templateBusy.value = true
    const result = await props.api(`/api/v1/notification-templates/${editingTemplate.id}`, { method: 'PUT', body: JSON.stringify({ name: editingTemplate.name, revision: editingTemplate.revision, content: contentPayload(templateContent) }) })
    editingTemplate.revision = result.revision
    templateOpen.value = false; await refresh(); ElMessage.success('模板已保存')
  } catch (reason) { templateError.value = reason.status === 409 ? '模板已被修改，请关闭后刷新模板列表，再重新编辑。' : errorMessage(reason) }
  finally { templateBusy.value = false }
}
</script>

<template>
  <div class="campus-page notifications-page">
    <div class="page-heading"><div><h1>通知中心</h1><p>从发送到设备显示，每一步都有回执。</p></div><div class="campus-actions"><el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button><el-button type="primary" :icon="Plus" :disabled="!canWrite" @click="openComposer()">{{ pending ? '恢复待确认请求' : '新建通知' }}</el-button></div></div>
    <el-alert v-if="demoMode" title="只读演示 · 可查看示例通知、模板与回执，也可打开编辑表单；发送和保存不会执行。" type="info" :closable="false" />
    <el-alert v-else-if="!canWrite" title="当前为只读审计账号，可查询通知和回执。" type="info" :closable="false" />
    <el-alert v-if="error" :title="`加载失败：${error}`" type="error" :closable="false" />
    <PageMetrics label="通知摘要" :items="[
      { label: '本页通知', value: loading ? null : rows.length, unit: '条', note: '当前分页的通知记录', icon: Bell },
      { label: '目标设备次数', value: loading ? null : counts.targets, unit: '次', note: '本页通知的接收设备累计', icon: Monitor, tone: 'violet' },
      { label: '人工确认', value: loading ? null : counts.acknowledged, unit: '次', note: '本页通知已收到的确认', icon: CircleCheck, tone: 'green' },
      { label: '可用模板', value: loading ? null : templates.length, unit: '份', note: '复用常用内容，快速起草', icon: DocumentCopy, tone: 'amber' }
    ]" />
    <div class="panel campus-panel">
      <el-tabs v-model="tab"><el-tab-pane label="通知记录" name="records" /><el-tab-pane label="通知模板" name="templates" /></el-tabs>
      <template v-if="tab === 'records'">
        <div class="campus-toolbar"><el-input v-model="query" :prefix-icon="Search" clearable placeholder="筛选本页通知标题" aria-label="筛选通知标题" /><span class="campus-muted">{{ updatedAt ? `更新于 ${formatTimestamp(updatedAt)}` : '尚未加载' }}</span></div>
        <el-table v-loading="loading" :data="visibleRows" empty-text="暂无通知，创建第一条校园通知">
          <el-table-column label="通知内容" min-width="280"><template #default="{ row }"><div class="notification-cell"><el-icon class="notification-mark" :class="{ important: row.priority !== 'NORMAL' }" aria-hidden="true"><Bell /></el-icon><div><button class="campus-row-link" @click="openDetail(row)">{{ row.title }}</button><small class="campus-subline">{{ modeLabel(row.mode) }} · {{ formatTimestamp(row.createdAt) }}</small></div></div></template></el-table-column>
          <el-table-column label="级别" width="85"><template #default="{ row }"><el-tag :type="tone(row.priority)" effect="light">{{ label(row.priority) }}</el-tag></template></el-table-column>
          <el-table-column label="接收设备" width="105"><template #default="{ row }">{{ row.targetCount }} 台</template></el-table-column>
          <el-table-column label="人工确认" width="125"><template #default="{ row }"><span class="campus-strong">{{ row.acknowledgedCount }}</span><span class="campus-muted"> / {{ row.targetCount }}</span><div class="notification-confirm-track" aria-hidden="true"><i :style="{ width: `${row.targetCount ? Math.min(100, Math.max(0, row.acknowledgedCount / row.targetCount * 100)) : 0}%` }" /></div></template></el-table-column>
          <el-table-column label="截止时间" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.expiresAt) }}</template></el-table-column>
          <el-table-column label="操作" width="88" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="openDetail(row)">查看回执</el-button></template></el-table-column>
        </el-table><CampusPager :offset="offset" :count="rows.length" :loading="loading" @change="page" />
      </template>
      <template v-else>
        <div class="campus-toolbar"><span class="campus-muted">复用通知内容，发送时单独选择设备。</span><el-button :icon="Plus" :disabled="!canWrite" @click="openTemplate()">新建模板</el-button></div>
        <div v-if="templates.length" class="campus-template-grid"><article v-for="item in templates" :key="item.id" class="campus-template"><div class="campus-template-head"><el-icon><DocumentCopy /></el-icon><strong>{{ item.name }}</strong><small>v{{ item.revision }}</small></div><h3>{{ item.content.title }}</h3><p>{{ item.content.body }}</p><div class="campus-template-foot"><span>{{ modeLabel(item.content.mode) }} · {{ item.content.ttlSeconds }} 秒</span><div><el-button link :disabled="!canWrite" @click="openTemplate(item)">编辑</el-button><el-button link type="primary" :disabled="!canWrite" @click="openComposer(item.content)">使用模板</el-button></div></div></article></div><el-empty v-else description="暂无模板，可创建常用通知内容" />
      </template>
    </div>
    <p class="campus-hint"><el-icon><Bell /></el-icon> 设备显示、指令执行成功均不等于人工已阅；系统通知仅记录“已交系统通知”。</p>

    <el-dialog v-model="compose" title="新建校园通知" width="920px" class="campus-dialog" :close-on-click-modal="false" :close-on-press-escape="!sending" :show-close="!sending">
      <el-alert v-if="pending" :title="`请求内容已固定，截止时间 ${formatTimestamp(pending.expiresAt)}。重试复用原请求标识；可关闭窗口核对记录。`" type="warning" :closable="false" />
      <el-alert v-if="submitError" :title="submitError" type="error" :closable="false" />
      <div class="campus-compose-grid"><el-form label-position="top" :disabled="sending || Boolean(pending)">
        <el-form-item label="通知标题"><el-input v-model="form.title" placeholder="例如：离校前请检查教室设备" maxlength="240" /></el-form-item>
        <el-form-item label="通知正文"><el-input v-model="form.body" type="textarea" :rows="6" placeholder="输入纯文本通知内容" /><small class="campus-muted">{{ [...form.body].length }} / 4000 字符</small></el-form-item>
        <div class="campus-form-row"><el-form-item label="通知级别"><el-select v-model="form.priority"><el-option label="普通" value="NORMAL" /><el-option label="重要" value="IMPORTANT" /><el-option label="紧急" value="URGENT" /></el-select></el-form-item><el-form-item label="显示方式"><el-select v-model="form.mode"><el-option v-for="[value, text] in notificationModes" :key="value" :label="text" :value="value" /></el-select></el-form-item></div>
        <div class="campus-form-row"><el-form-item label="显示时长（秒）"><el-input-number v-model="form.ttlSeconds" :min="1" :max="300" /></el-form-item><el-form-item label="投递有效期（分钟）"><el-input-number v-model="form.expiresMinutes" :min="1" :max="1440" /></el-form-item></div>
      </el-form><div><h3 class="campus-section-title">接收设备</h3><DevicePicker v-model="devices" :api="api" :demo-mode="demoMode" capability="SEND_MESSAGE" :disabled="sending || Boolean(pending)" /><div class="campus-note">预览 · {{ modeLabel(form.mode) }}<strong>{{ form.title || '通知标题' }}</strong><p>{{ form.body || '通知内容将以纯文本显示。' }}</p></div></div></div>
      <template #footer><div class="campus-dialog-footer"><el-button :disabled="sending" @click="resetDraft">清空并新建草稿</el-button><div><el-button :disabled="sending" @click="compose = false">关闭</el-button><el-button type="primary" :disabled="!writable" :loading="sending" @click="send(quietRequired)">{{ demoMode ? '演示模式不可发送' : quietRequired ? '确认静默覆盖' : pending ? '按原请求重试' : `发送到 ${devices.length} 台设备` }}</el-button></div></div></template>
    </el-dialog>

    <el-dialog v-model="templateOpen" :title="editingTemplate.revision ? '编辑通知模板' : '新建通知模板'" width="560px" class="campus-dialog" :close-on-click-modal="false">
      <el-alert v-if="templateError" :title="templateError" type="error" :closable="false" />
      <el-form label-position="top" :disabled="templateBusy"><el-form-item label="模板名称"><el-input v-model="editingTemplate.name" maxlength="128" /></el-form-item><el-form-item label="通知标题"><el-input v-model="templateContent.title" /></el-form-item><el-form-item label="通知正文"><el-input v-model="templateContent.body" type="textarea" :rows="5" /></el-form-item><div class="campus-form-row"><el-form-item label="级别"><el-select v-model="templateContent.priority"><el-option label="普通" value="NORMAL" /><el-option label="重要" value="IMPORTANT" /><el-option label="紧急" value="URGENT" /></el-select></el-form-item><el-form-item label="显示方式"><el-select v-model="templateContent.mode"><el-option v-for="[value, text] in notificationModes" :key="value" :label="text" :value="value" /></el-select></el-form-item></div><el-form-item label="显示时长（秒）"><el-input-number v-model="templateContent.ttlSeconds" :min="1" :max="300" /></el-form-item></el-form>
      <template #footer><el-button @click="templateOpen = false">取消</el-button><el-button type="primary" :loading="templateBusy" :disabled="!writable" @click="saveTemplate">保存模板</el-button></template>
    </el-dialog>

    <el-drawer v-model="detailOpen" title="通知详情与回执" size="min(860px, 100vw)" class="campus-drawer"><div v-loading="detailLoading"><el-alert v-if="detailError" :title="detailError" type="error" :closable="false" /><template v-if="detail"><div class="campus-detail-heading"><el-tag :type="tone(detail.notification.priority)">{{ label(detail.notification.priority) }}</el-tag><h2>{{ detail.notification.title }}</h2><p>{{ modeLabel(detail.notification.mode) }} · {{ detail.notification.ttlSeconds }} 秒 · {{ formatTimestamp(detail.notification.createdAt) }}</p></div><div class="campus-message-body">{{ detail.notification.body }}</div><div class="campus-section-heading"><h3>逐设备回执</h3><el-button link type="primary" @click="loadDetail(detail.notification.id)">更新回执</el-button></div><el-table :data="detail.deliveries"><el-table-column label="设备" min-width="170"><template #default="{ row }"><div class="campus-cell"><strong>{{ row.name || row.sn }}</strong><small>{{ row.sn }}</small></div></template></el-table-column><el-table-column label="指令状态" min-width="115"><template #default="{ row }"><el-tag :type="tone(row.commandStatus)">{{ label(row.commandStatus) }}</el-tag></template></el-table-column><el-table-column label="通知回执" min-width="125"><template #default="{ row }"><el-tag :type="tone(row.state)">{{ label(row.state) }}</el-tag></template></el-table-column><el-table-column label="错误" min-width="140"><template #default="{ row }">{{ row.error || '—' }}</template></el-table-column></el-table><h3 class="campus-section-title">事件历史</h3><el-table :data="detail.events" empty-text="尚无设备事件"><el-table-column label="设备" min-width="160"><template #default="{ row }">{{ eventDevice(row) }}</template></el-table-column><el-table-column label="事件" min-width="120"><template #default="{ row }">{{ label(row.state) }}</template></el-table-column><el-table-column label="设备时间" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.businessTs) }}</template></el-table-column><el-table-column label="服务端收到" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.receivedAt) }}</template></el-table-column></el-table><p class="campus-hint">保留重复及乱序事件依据，终态不会因迟到回执退回。</p></template></div></el-drawer>
  </div>
</template>
