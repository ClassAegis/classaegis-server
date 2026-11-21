<script setup>
import { computed, inject, onActivated, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import QRCode from 'qrcode'
import { Plus, Tickets, Clock, CircleCheck, FullScreen, Upload } from '@element-plus/icons-vue'
import PageMetrics from '../PageMetrics.vue'
import DevicePicker from '../campus/DevicePicker.vue'
import { uid, requireValue, transitionTicket, repairUrl } from '../../utils/smart-workspace.js'
import { formatTimestamp } from '../../utils/datetime.js'
import { normalize } from '../../utils/campus.js'
const ctx=inject('smart-console'),state=ctx.state,query=ref(''),filter=ref(''),open=ref(false),detail=ref(null),detailOpen=ref(false),form=reactive({}),photos=ref([]),photoInput=ref(null),uploading=ref(false),note=ref(''),assignee=ref(''),qrOpen=ref(false),qrDevice=ref(''),qrData=ref(''),qrLink=ref(''),qrError=ref('')
const labels={NEW:'待派单',ASSIGNED:'已派单',IN_PROGRESS:'处理中',RESOLVED:'待回访',CLOSED:'已关闭'}
const tone=s=>({NEW:'warning',ASSIGNED:'primary',IN_PROGRESS:'primary',RESOLVED:'success',CLOSED:'info'}[s])
const device=id=>ctx.devices.find(d=>d.id===id)
const rows=computed(()=>ctx.demoMode ? state.tickets.filter(t=>(!filter.value||t.state===filter.value)&&`${t.id} ${t.title} ${device(t.deviceId)?.name||''}`.toLowerCase().includes(query.value.toLowerCase())) : liveRows.value)
const endpoint = '/api/v1/ops/work-orders'
const liveRows = ref([]), counts = ref({}), total = ref(0), page = ref(1), loading = ref(false), error = ref('')
const busy = ref(false), detailLoading = ref(false), detailError = ref('')
const selected = ref([]), qrSelected = ref([]), assignees = ref([])
const scannedDevice = ref(null)
const ctxApi = (path, options) => ctx.api(path, options)
const photoLimit = computed(() => ctx.demoMode ? 2 * 1024 * 1024 : 220 * 1024)
const qrMachine = computed(() => ctx.demoMode ? device(qrDevice.value) : qrSelected.value[0])
const count = type => ctx.demoMode ? state.tickets.filter(t => t.state === type).length : counts.value[type] || 0
const canMove = next => ctx.editable && (ctx.demoMode || detail.value?.allowedTransitions?.includes(next))
let listGeneration = 0, detailGeneration = 0
let pendingBody = '', pendingId = '', consumedQr = false

async function refresh(reset = false) {
  if (ctx.demoMode) return
  if (reset) page.value = 1
  const generation = ++listGeneration
  loading.value = true
  try {
    const params = new URLSearchParams({ q: query.value.trim(), state: filter.value || '', offset: (page.value - 1) * 20, limit: 20 })
    const result = await ctx.api(endpoint + '?' + params)
    if (generation !== listGeneration) return
    liveRows.value = normalize(result.items)
    counts.value = result.counts
    total.value = result.total
    error.value = ''
  } catch (reason) {
    if (generation === listGeneration) error.value = reason.message
  } finally {
    if (generation === listGeneration) loading.value = false
  }
}
function cleanPhotos(){photos.value.forEach(p=>URL.revokeObjectURL(p.url));photos.value=[]}
function create(machine) {
  cleanPhotos()
  selected.value = machine ? [machine] : []
  Object.assign(form, { deviceId: machine?.id || '', title: '', description: '', priority: 'NORMAL' })
  pendingBody = ''; pendingId = ''
  open.value = true
}
async function attach(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length || uploading.value || busy.value) return
  const staged = []
  uploading.value = true
  try {
    requireValue(photos.value.length + files.length <= 3, '最多添加 3 张照片')
    for (const file of files) {
      requireValue(file.size > 0 && file.size <= photoLimit.value && ['image/jpeg', 'image/png'].includes(file.type), '照片类型或大小超出限制')
      requireValue(file.name.length <= 100, '照片文件名最多 100 个字符')
      const bytes = new Uint8Array(await file.arrayBuffer())
      const png = [137,80,78,71,13,10,26,10].every((byte, i) => bytes[i] === byte)
      requireValue(file.type === 'image/png' ? png : bytes[0] === 255 && bytes[1] === 216 && bytes[2] === 255, '照片格式与内容不符')
      const base64 = ctx.demoMode ? undefined : bytes.toBase64?.() || btoa(Array.from(bytes, byte => String.fromCharCode(byte)).join(''))
      staged.push({ id: uid(), name: file.name, mime: file.type, url: URL.createObjectURL(file), base64 })
    }
    if (open.value) photos.value.push(...staged)
    else staged.forEach(photo => URL.revokeObjectURL(photo.url))
  } catch (reason) {
    staged.forEach(photo => URL.revokeObjectURL(photo.url))
    ElMessage.error(reason.message)
  } finally { uploading.value = false }
}
function removePhoto(index) {
  URL.revokeObjectURL(photos.value[index].url)
  photos.value.splice(index, 1)
}
async function save() {
  if (!ctx.editable || busy.value || uploading.value) return
  busy.value = true
  try {
    const machine = ctx.demoMode ? device(form.deviceId) : selected.value[0]
    requireValue(machine, '请选择关联设备')
    requireValue(form.title?.trim() && form.description?.trim(), '请填写问题标题与故障描述')
    const fields = { ...form, deviceId: machine.id, title: form.title.trim(), description: form.description.trim() }
    let ticket
    if (ctx.demoMode) {
      const now = Date.now()
      ticket = { ...fields, id: 'WO-' + uid().slice(0,8).toUpperCase(), state:'NEW', assignee:'', reporter:ctx.username, createdAt:now, photos:photos.value, history:[{at:now,actor:ctx.username,text:'提交报修'}] }
      state.tickets.unshift(ticket)
      photos.value = []
    } else {
      const payload = { ...fields, photos: photos.value.map(({name, mime, base64}) => ({name, mime, base64})) }
      const fingerprint = JSON.stringify(payload)
      if (fingerprint !== pendingBody) {
        pendingId = uid()
        pendingBody = fingerprint
      }
      ticket = await ctx.api(endpoint, { method: 'POST', body: JSON.stringify({ ...payload, requestId: pendingId }) })
      pendingBody = ''
    }
    open.value = false
    ElMessage.success(ctx.demoMode ? '演示工单已保存' : '报修已提交')
    if (!ctx.demoMode) await refresh(true)
    await show(ticket)
  } catch (reason) { ElMessage.error(reason.message) }
  finally { busy.value = false }
}
function applyDetail(value) {
  detail.value = value
  note.value = ''
  assignee.value = ctx.demoMode ? value.assignee || '' : value.assigneeId || ''
}
async function show(row) {
  if (!row) return
  detailError.value = ''
  detailOpen.value = true
  if (ctx.demoMode) { applyDetail(row); return }
  detail.value = null
  detailLoading.value = true
  const generation = ++detailGeneration
  try {
    const value = normalize(await ctx.api(endpoint + '/' + row.id))
    if (generation !== detailGeneration || !detailOpen.value) return
    applyDetail(value)
    if (value.allowedTransitions.includes('ASSIGNED')) {
      const accounts = normalize(await ctx.api(endpoint + '/assignees'))
      if (generation === detailGeneration) assignees.value = accounts
    }
  } catch (reason) { if (generation === detailGeneration) detailError.value = reason.message }
  finally { if (generation === detailGeneration) detailLoading.value = false }
}
async function loadPhoto(photo) {
  const id = detail.value?.id
  if (!id || photo.url || photo.loading) return
  photo.loading = true
  try {
    const data = await ctx.api(endpoint + '/' + id + '/photos/' + photo.id)
    if (detail.value?.id === id) photo.url = 'data:' + data.mime + ';base64,' + data.base64
  } catch (reason) { ElMessage.error(reason.message) }
  finally { photo.loading = false }
}
async function move(next) {
  if (!canMove(next) || busy.value) return
  if (ctx.demoMode) return ctx.act(() => {
    transitionTicket(detail.value, next, ctx.username, note.value, assignee.value)
    note.value = ''
  })
  const id = detail.value.id
  busy.value = true
  try {
    const response = await ctx.api(endpoint + '/' + id + '/transitions', {
      method: 'POST',
      body: JSON.stringify({ state: next, revision: detail.value.revision, note: note.value, assigneeId: assignee.value }),
    })
    applyDetail(normalize(response))
    await refresh()
    ElMessage.success('处理记录已保存')
  } catch (reason) {
    if (reason.status === 409) await show({ id })
    ElMessage.error(reason.message)
  } finally { busy.value = false }
}
async function renderQr(machine) {
  qrData.value = ''
  qrLink.value = ''
  qrError.value = ''
  if (!machine) return
  try {
    const link = new URL(repairUrl(location.href, machine.id, ctx.demoMode))
    if (!ctx.demoMode) link.searchParams.set('portal', 'teacher')
    const data = await QRCode.toDataURL(link.href, { width: 240, margin: 3, errorCorrectionLevel: 'M' })
    if (qrMachine.value?.id === machine.id) { qrLink.value = link.href; qrData.value = data }
  } catch (reason) { qrError.value = reason.message }
}
function qr() {
  qrDevice.value = ctx.devices[0]?.id || ''
  qrSelected.value = []
  qrOpen.value = true
}
watch(qrMachine, renderQr)
watch(() => state.focusTicket, id => {
  if (!id) return
  state.focusTicket = ''
  show(ctx.demoMode ? state.tickets.find(t => t.id === id) : { id })
}, { immediate: true })
onActivated(async () => {
  await refresh()
  const id = new URLSearchParams(location.search).get('repairDevice')
  if (!id || consumedQr || !ctx.editable) return
  consumedQr = true
  try {
    const lookup = ctx.teacher ? endpoint + '/repair-device/' : '/api/v1/devices/'
    const machine = ctx.demoMode ? device(id) : normalize(await ctx.api(lookup + encodeURIComponent(id)))
    if (machine) { scannedDevice.value = machine; create(machine) }
  } catch (reason) { ElMessage.error(reason.message) }
})
onBeforeUnmount(cleanPhotos)
</script>
<template><div class="smart-stack"><PageMetrics label="工单摘要" :items="[{label:'待派单',value:count('NEW'),unit:'单',note:'等待分配处理人',icon:Tickets,tone:'amber'},{label:'处理中',value:count('ASSIGNED') + count('IN_PROGRESS'),unit:'单',note:'派单后跟进处理进展',icon:Clock},{label:'待回访与关闭',value:count('RESOLVED') + count('CLOSED'),unit:'单',note:'修复后确认实际使用情况',icon:CircleCheck,tone:'green'}]"/>
<section class="fx-panel"><div class="fx-section-title"><div><h3>报修工作台</h3><p>设备、故障描述、照片与处理时间线放在同一处。</p></div><div class="smart-actions"><el-button v-if="!ctx.teacher" :icon="FullScreen" @click="qr">设备二维码</el-button><el-button type="primary" :icon="Plus" :disabled="!ctx.editable || (ctx.teacher && !scannedDevice)" @click="create(scannedDevice)">提交报修</el-button></div></div><div class="fx-toolbar fx-wrap"><el-input v-model="query" maxlength="100" clearable @clear="refresh(true)" @keyup.enter="refresh(true)" placeholder="搜索工单、问题或设备" aria-label="搜索报修工单"/><el-select v-model="filter" clearable placeholder="全部状态" @change="refresh(true)"><el-option v-for="(name,key) in labels" :key="key" :value="key" :label="name"/></el-select><el-button v-if="!ctx.demoMode" :loading="loading" @click="refresh(true)">查询</el-button></div><el-alert v-if="error" type="error" :title="error" :closable="false"/><el-table v-loading="loading" :data="rows" empty-text="暂无工单，可从设备二维码进入报修"><el-table-column label="问题" min-width="240"><template #default="{row}"><button class="campus-row-link" @click="show(row)">{{row.title}}</button><small class="fx-secondary">{{row.id}} · {{row.reporter}}</small></template></el-table-column><el-table-column label="设备" min-width="160"><template #default="{row}">{{row.deviceName || device(row.deviceId)?.name}}<small class="fx-secondary">{{row.deviceSn || device(row.deviceId)?.sn}}</small></template></el-table-column><el-table-column label="优先级" width="90"><template #default="{row}"><el-tag :type="row.priority==='HIGH'?'danger':'info'">{{row.priority==='HIGH'?'紧急':'普通'}}</el-tag></template></el-table-column><el-table-column label="状态" width="100"><template #default="{row}"><el-tag :type="tone(row.state)">{{labels[row.state]}}</el-tag></template></el-table-column><el-table-column label="接单人" min-width="100"><template #default="{row}">{{row.assignee||'待分配'}}</template></el-table-column><el-table-column label="创建时间" min-width="170"><template #default="{row}">{{formatTimestamp(row.createdAt)}}</template></el-table-column><el-table-column label="操作" width="80" fixed="right"><template #default="{row}"><el-button link type="primary" @click="show(row)">{{ ctx.teacher ? '查看' : '处理' }}</el-button></template></el-table-column></el-table><el-pagination v-if="!ctx.demoMode && total > 20" v-model:current-page="page" :page-size="20" :total="total" layout="total, prev, pager, next" @current-change="refresh()"/></section>
<el-dialog v-model="open" title="提交设备报修" width="620px" class="fx-dialog" :close-on-click-modal="false" :close-on-press-escape="!busy && !uploading" :show-close="!busy && !uploading" @closed="cleanPhotos"><el-form label-position="top" :disabled="busy"><div class="fx-form-grid"><el-form-item label="关联设备"><el-select v-if="ctx.demoMode" v-model="form.deviceId" filterable><el-option v-for="d in ctx.devices" :key="d.id" :value="d.id" :label="`${d.name} · ${d.sn}`"/></el-select><span v-else-if="ctx.teacher">{{ selected[0]?.name }} · {{ selected[0]?.sn }}</span><DevicePicker v-else v-model="selected" :api="ctxApi" :max="1" :disabled="busy" hint=""/></el-form-item><el-form-item label="优先级"><el-radio-group v-model="form.priority"><el-radio value="NORMAL">普通</el-radio><el-radio value="HIGH">紧急</el-radio></el-radio-group></el-form-item></div><el-form-item label="问题标题"><el-input v-model="form.title" maxlength="100" placeholder="例如：课件播放没有声音"/></el-form-item><el-form-item label="故障描述"><el-input v-model="form.description" type="textarea" :rows="4" maxlength="1500" placeholder="描述发生时间、现象及已尝试的处理"/></el-form-item><el-form-item label="故障照片"><div><el-button :icon="Upload" :loading="uploading" :disabled="uploading||photos.length>=3" @click="photoInput.click()">添加照片</el-button><small class="fx-inline-note">最多 3 张 PNG/JPEG，每张 {{ctx.demoMode ? '2 MiB' : '220 KiB'}}。</small><input ref="photoInput" type="file" accept="image/png,image/jpeg" multiple hidden @change="attach"/><div class="smart-photo-list"><div v-for="(p,i) in photos" :key="p.id"><img :src="p.url" :alt="p.name"/><el-button link type="danger" @click="removePhoto(i)">移除</el-button></div></div></div></el-form-item></el-form><template #footer><el-button :disabled="busy || uploading" @click="open=false">取消</el-button><el-button type="primary" :loading="busy" :disabled="!ctx.editable||uploading" @click="save">{{ctx.demoMode ? '保存演示工单' : '提交报修'}}</el-button></template></el-dialog>
<el-drawer v-model="detailOpen" title="工单详情" size="min(650px,100vw)" class="smart-drawer"><div v-loading="detailLoading"><el-alert v-if="detailError" type="error" :title="detailError" :closable="false"/><template v-if="detail"><div class="smart-ticket-title"><el-tag :type="tone(detail.state)">{{labels[detail.state]}}</el-tag><h2>{{detail.title}}</h2><p>{{detail.id}} · {{detail.deviceName || device(detail.deviceId)?.name}} · {{detail.reporter}}</p></div><p class="smart-message">{{detail.description}}</p><div class="smart-photo-list"><div v-for="p in detail.photos" :key="p.id"><a v-if="p.url" :href="p.url" :download="p.name"><img :src="p.url" :alt="p.name"/></a><el-button v-else :loading="p.loading" @click="loadPhoto(p)">{{p.name}}</el-button></div></div><h3 class="smart-subtitle">处理时间线</h3><el-timeline><el-timeline-item v-for="(event,i) in detail.history" :key="i" :timestamp="formatTimestamp(event.at)"><strong>{{event.actor}}</strong><p>{{event.text}}</p></el-timeline-item></el-timeline><template v-if="ctx.demoMode ? detail.state !== 'CLOSED' : detail.allowedTransitions.length"><el-form label-position="top"><el-form-item v-if="detail.state==='NEW'" label="分配给"><el-input v-if="ctx.demoMode" v-model="assignee" maxlength="50" placeholder="演示接单人姓名"/><el-select v-else v-model="assignee" filterable placeholder="选择接单账号"><el-option v-for="account in assignees" :key="account.id" :value="account.id" :label="account.displayName + ' · ' + account.username"/></el-select></el-form-item><el-form-item label="处理说明"><el-input v-model="note" type="textarea" :rows="3" maxlength="500" placeholder="说明处理、修复或回访结果"/></el-form-item></el-form><div class="smart-actions"><el-button v-if="detail.state==='NEW'" type="primary" :disabled="busy || !canMove('ASSIGNED')" @click="move('ASSIGNED')">确认派单</el-button><el-button v-if="detail.state==='ASSIGNED'" type="primary" :disabled="busy || !canMove('IN_PROGRESS')" @click="move('IN_PROGRESS')">开始处理</el-button><el-button v-if="detail.state==='IN_PROGRESS'" type="primary" :disabled="busy || !canMove('RESOLVED')" @click="move('RESOLVED')">提交修复结果</el-button><template v-if="detail.state==='RESOLVED'"><el-button :disabled="busy || !canMove('IN_PROGRESS')" @click="move('IN_PROGRESS')">重新处理</el-button><el-button type="primary" :disabled="busy || !canMove('CLOSED')" @click="move('CLOSED')">回访通过并关闭</el-button></template></div></template></template></div></el-drawer>
<el-dialog v-model="qrOpen" title="设备报修二维码" width="470px" class="fx-dialog"><el-select v-if="ctx.demoMode" v-model="qrDevice" filterable aria-label="二维码关联设备"><el-option v-for="d in ctx.devices" :key="d.id" :label="`${d.name} · ${d.sn}`" :value="d.id"/></el-select><DevicePicker v-else v-model="qrSelected" :api="ctxApi" :max="1" hint=""/><div class="smart-qr"><img v-if="qrData" :src="qrData" alt="设备报修入口二维码"/><p v-if="qrError">{{qrError}}</p><strong>{{qrMachine?.name}}</strong><code>{{qrLink}}</code><p>链接预选设备，正式入口使用教师账号登录。当前 localhost 地址仅适合本机预览；部署后需使用手机可访问的校内域名。</p><a v-if="qrData" :href="qrData" :download="`repair-${qrMachine?.sn}.png`" class="smart-download">下载二维码</a></div></el-dialog>
</div></template>
