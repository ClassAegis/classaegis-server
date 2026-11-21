<script setup>
import { computed, inject, onActivated, reactive, ref } from 'vue'
import { Edit, Tickets } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { clone, dayString, validDay, requireValue, uid } from '../../utils/smart-workspace.js'
import { formatTimestamp } from '../../utils/datetime.js'
import { normalize } from '../../utils/campus.js'

const ctx = inject('smart-console')
const endpoint = '/api/v1/ops/asset-lifecycle'
const pageSize = 20
const query = ref('')
const modal = ref('')
const selected = ref(null)
const form = reactive({})
const liveRows = ref([]), total = ref(0), page = ref(1)
const detail = ref(null), eventPage = ref(1), orderPage = ref(1)
const loading = ref(false), detailLoading = ref(false), saving = ref(false)
const listError = ref(''), detailError = ref('')
let listRequest = 0, detailRequest = 0, pendingEvent = null
const labels = { IN_USE: '在用', REPAIR: '维修中', RETIRED: '已报废' }
const events = { REPAIR: '开始维修', RETURN: '恢复使用', PART: '更换配件', RETIRE: '报废' }
const rows = computed(() => ctx.demoMode ? ctx.state.assets.map(asset => ({ asset, device: ctx.devices.find(d => d.id === asset.id) }))
  .filter(({device}) => device && [device.name, device.sn].some(v => v.toLowerCase().includes(query.value.trim().toLowerCase())))
  : liveRows.value.map(asset => ({ asset, device: asset })))
const related = computed(() => ctx.demoMode ? ctx.state.tickets.filter(t => t.deviceId === selected.value?.id) : detail.value?.workOrders ?? [])
const history = computed(() => ctx.demoMode ? selected.value?.history ?? [] : detail.value?.history ?? [])
const eventChoices = computed(() => Object.entries(events).filter(([type]) =>
  type === 'REPAIR' ? selected.value?.state === 'IN_USE' : type === 'RETURN' ? selected.value?.state === 'REPAIR' : true))

async function refresh(reset = false) {
  if (ctx.demoMode) return
  if (reset) page.value = 1
  const request = ++listRequest
  loading.value = true
  listError.value = ''
  try {
    const params = new URLSearchParams({ q: query.value.trim(), offset: (page.value - 1) * pageSize, limit: pageSize })
    const result = normalize(await ctx.api(endpoint + '?' + params))
    if (request !== listRequest) return
    liveRows.value = result.items
    total.value = result.total
  } catch (reason) {
    if (request === listRequest) listError.value = reason.message
  } finally {
    if (request === listRequest) loading.value = false
  }
}

async function loadDetail() {
  if (ctx.demoMode || !selected.value) return
  const request = ++detailRequest
  detailLoading.value = true
  detailError.value = ''
  try {
    const params = new URLSearchParams({ eventOffset: (eventPage.value - 1) * pageSize, orderOffset: (orderPage.value - 1) * pageSize, limit: pageSize })
    const result = normalize(await ctx.api(endpoint + '/' + selected.value.id + '?' + params))
    if (request === detailRequest) detail.value = result
  } catch (reason) {
    if (request === detailRequest) detailError.value = reason.message
  } finally {
    if (request === detailRequest) detailLoading.value = false
  }
}

function edit(asset, mode) {
  selected.value = asset
  detail.value = null
  detailError.value = ''
  pendingEvent = null
  eventPage.value = orderPage.value = 1
  Object.assign(form, mode === 'profile' ? { ...clone(asset), supplier: asset.supplier ?? '', cost: asset.cost == null ? 0 : Number(asset.cost) }
    : { type: asset.state === 'REPAIR' ? 'RETURN' : 'REPAIR', note: '' })
  modal.value = mode
  if (mode === 'history') loadDetail()
}

function close() {
  ++detailRequest
  detailLoading.value = false
  modal.value = ''
}

async function saveLive() {
  if (!ctx.editable || saving.value) return
  const asset = selected.value
  const profile = modal.value === 'profile'
  let body
  if (profile) {
    const { purchasedAt, warrantyUntil, supplier, cost } = form
    body = { purchasedAt: purchasedAt || '', warrantyUntil: warrantyUntil || '', supplier, cost, revision: asset.revision }
  } else {
    body = { type: form.type, note: form.note.trim(), revision: asset.revision }
    const key = JSON.stringify(body)
    if (pendingEvent?.key !== key) pendingEvent = { key, id: uid() }
    body.requestId = pendingEvent.id
  }
  detailError.value = ''
  saving.value = true
  try {
    await ctx.api(endpoint + '/' + asset.id + (profile ? '' : '/events'), {
      method: profile ? 'PUT' : 'POST', body: JSON.stringify(body),
    })
    close()
    ElMessage.success('已保存资产履历')
    await refresh()
  } catch (reason) {
    detailError.value = reason.message
    if (reason.code === 'E_REVISION_CONFLICT') await refresh()
  } finally { saving.value = false }
}

function save() {
  if (!ctx.demoMode) return saveLive()
  ctx.act(() => {
    const asset = selected.value
    if (modal.value === 'profile') {
      requireValue(validDay(form.purchasedAt) && (!form.warrantyUntil || validDay(form.warrantyUntil) && form.warrantyUntil >= form.purchasedAt), '请检查采购及保修日期')
      requireValue(Number.isFinite(form.cost) && form.cost >= 0, '采购金额无效')
      for (const key of ['purchasedAt', 'warrantyUntil', 'supplier', 'cost']) asset[key] = form[key]
    } else {
      requireValue(form.note?.trim() && events[form.type], '请选择事项并填写说明')
      requireValue(asset.state !== 'RETIRED', '已报废资产不能继续变更')
      requireValue(form.type !== 'RETURN' || asset.state === 'REPAIR', '仅维修中的资产可恢复使用')
      requireValue(form.type !== 'REPAIR' || asset.state === 'IN_USE', '该设备已在维修中')
      asset.state = { REPAIR: 'REPAIR', RETURN: 'IN_USE', RETIRE: 'RETIRED' }[form.type] || asset.state
      asset.history.unshift({ at: Date.now(), actor: ctx.username, type: form.type, note: form.note.trim() })
    }
    modal.value = ''
  })
}
onActivated(() => refresh())
</script>

<template>
  <section class="fx-panel">
    <div class="fx-toolbar"><el-input v-model="query" maxlength="128" clearable placeholder="搜索设备名称、SN 或资产编号" aria-label="搜索资产" @keyup.enter="refresh(true)" @clear="refresh(true)"/><el-button v-if="!ctx.demoMode" :loading="loading" @click="refresh(true)">查询</el-button></div>
    <el-alert v-if="listError" :title="listError" type="error" :closable="false"/>
    <el-table v-loading="loading" :data="rows" empty-text="暂无资产履历">
      <el-table-column label="设备" min-width="180"><template #default="{row}"><strong>{{ row.device.name }}</strong><small class="fx-secondary">{{ row.device.sn }}</small></template></el-table-column>
      <el-table-column label="采购日期" min-width="120"><template #default="{row}">{{ row.asset.purchasedAt || '未登记' }}</template></el-table-column>
      <el-table-column label="保修到期" min-width="140"><template #default="{row}">{{ row.asset.warrantyUntil || '未登记' }} <el-tag v-if="row.asset.warrantyUntil && row.asset.warrantyUntil < dayString()" size="small" type="warning">已过期</el-tag></template></el-table-column>
      <el-table-column label="状态" min-width="110"><template #default="{row}"><el-tag :type="row.asset.state === 'IN_USE' ? 'success' : 'info'">{{ labels[row.asset.state] }}</el-tag></template></el-table-column>
      <el-table-column label="操作" min-width="215"><template #default="{row}"><el-button link :icon="Tickets" @click="edit(row.asset, 'history')">履历</el-button><el-button link :icon="Edit" :disabled="!ctx.editable" @click="edit(row.asset, 'profile')">编辑</el-button><el-button link type="primary" :disabled="!ctx.editable || row.asset.state === 'RETIRED'" @click="edit(row.asset, 'event')">登记事项</el-button></template></el-table-column>
    </el-table>
    <el-pagination v-if="!ctx.demoMode && total > pageSize" v-model:current-page="page" layout="total, prev, pager, next" :page-size="pageSize" :total="total" @current-change="refresh()"/>
  </section>
  <el-dialog :model-value="!!modal" @close="close" :title="{profile:'编辑资产资料',event:'登记资产事项',history:'资产履历'}[modal]" width="min(650px, 94vw)" class="fx-dialog" :show-close="!saving" :close-on-click-modal="false" :close-on-press-escape="!saving">
    <el-alert v-if="detailError" :title="detailError" type="error" :closable="false"/>
    <el-form v-if="modal === 'profile'" :disabled="saving" label-position="top" class="fx-form-grid">
      <el-form-item label="采购日期"><el-date-picker v-model="form.purchasedAt" value-format="YYYY-MM-DD"/></el-form-item>
      <el-form-item label="保修到期"><el-date-picker v-model="form.warrantyUntil" value-format="YYYY-MM-DD"/></el-form-item>
      <el-form-item label="供应商"><el-input v-model="form.supplier" maxlength="80"/></el-form-item>
      <el-form-item label="采购金额（元）"><el-input-number v-model="form.cost" :min="0" :max="9999999999.99" :precision="2"/></el-form-item>
    </el-form>
    <el-form v-else-if="modal === 'event'" :disabled="saving" label-position="top">
      <el-form-item label="事项"><el-select v-model="form.type"><el-option v-for="[key,title] in eventChoices" :key="key" :value="key" :label="title"/></el-select></el-form-item>
      <el-form-item label="说明"><el-input v-model="form.note" type="textarea" :rows="3" maxlength="500"/></el-form-item>
    </el-form>
    <div v-else-if="selected" v-loading="detailLoading">
      <h3 class="smart-subtitle">登记事项</h3>
      <el-table :data="history" empty-text="暂无履历"><el-table-column label="事项"><template #default="{row}">{{ events[row.type] }}</template></el-table-column><el-table-column prop="note" label="说明"/><el-table-column prop="actor" label="登记人"/><el-table-column label="时间" min-width="160"><template #default="{row}">{{ formatTimestamp(row.at) }}</template></el-table-column></el-table>
      <el-pagination v-if="detail?.eventTotal > pageSize" v-model:current-page="eventPage" layout="prev, pager, next" :page-size="pageSize" :total="detail.eventTotal" @current-change="loadDetail"/>
      <h3 class="smart-subtitle">关联工单</h3>
      <p v-if="!related.length" class="fx-muted">暂无关联工单</p>
      <div v-for="ticket in related" :key="ticket.id"><el-button link type="primary" @click="close(); ctx.state.focusTicket = ticket.id; ctx.navigate('work-orders')">{{ ticket.title }}</el-button></div>
      <el-pagination v-if="detail?.orderTotal > pageSize" v-model:current-page="orderPage" layout="prev, pager, next" :page-size="pageSize" :total="detail.orderTotal" @current-change="loadDetail"/>
    </div>
    <template #footer><el-button :disabled="saving" @click="close">关闭</el-button><el-button v-if="modal !== 'history'" type="primary" :loading="saving" :disabled="!ctx.editable" @click="save">保存</el-button></template>
  </el-dialog>
</template>
