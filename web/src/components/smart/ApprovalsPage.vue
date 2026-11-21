<script setup>
import { computed, inject, reactive, ref } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import SmartTargets from './SmartTargets.vue'
import { clone, createApproval, decideApproval, simulateApproved, requireValue } from '../../utils/smart-workspace.js'
import { formatTimestamp } from '../../utils/datetime.js'

const ctx = inject('smart-console')
const state = ctx.state
const settings = reactive(clone(state.approvalSettings))
const form = reactive({ action: 'SHUTDOWN', deviceIds: [], reason: '' })
const open = ref(false)
const selected = ref(null)
const note = ref('')
const results = ref([])
const actions = { SHUTDOWN: '批量关机', UNINSTALL: '软件卸载', POLICY: '策略变更' }
const states = { PENDING: '待审批', APPROVED: '已批准', REJECTED: '已拒绝' }
const reviewer = '演示复核员'
const targetRows = computed(() => ctx.devices.filter(device => form.deviceIds.includes(device.id)))
function saveSettings() {
  ctx.act(() => {
    requireValue(Number.isInteger(settings.threshold) && settings.threshold >= 1 && settings.threshold <= 100, '设备阈值须为 1—100 台')
    requireValue(Number.isInteger(settings.expiresHours) && settings.expiresHours >= 1 && settings.expiresHours <= 168, '有效期须为 1—168 小时')
    Object.assign(state.approvalSettings, clone(settings))
  })
}
function request() {
  ctx.act(() => {
    const row = createApproval(form, ctx.devices, ctx.username, state.approvalSettings.expiresHours)
    row.thresholdReached = row.deviceIds.length >= state.approvalSettings.threshold
    state.approvals.unshift(row)
    open.value = false
    show(state.approvals[0])
  }, '演示申请已提交')
}
function show(row) {
  selected.value = row
  note.value = ''
  results.value = []
}
function decide(decision) {
  ctx.act(() => decideApproval(selected.value, decision, reviewer, note.value), '演示审批已记录')
}
function preview() {
  ctx.act(() => {
    results.value = simulateApproved(selected.value, ctx.devices)
    selected.value.history.push({at: Date.now(), actor: ctx.username, note: '生成逐设备执行预览'})
  }, '已生成执行预览')
}
</script>

<template>
  <div class="smart-stack">
    <section class="fx-panel">
      <div class="fx-section-title"><div><h3>审批规则</h3><p>申请人与复核员分离，审批后按原设备范围预览。</p></div></div>
      <el-form inline :disabled="!ctx.editable" @submit.prevent>
        <el-form-item label="批量阈值（台）"><el-input-number v-model="settings.threshold" :min="1" :max="100"/></el-form-item>
        <el-form-item label="申请有效期（小时）"><el-input-number v-model="settings.expiresHours" :min="1" :max="168"/></el-form-item>
        <el-form-item><el-button @click="saveSettings">保存演示规则</el-button></el-form-item>
      </el-form>
    </section>
    <section class="fx-panel">
      <div class="fx-section-title"><h3>审批申请</h3><el-button type="primary" :icon="Plus" :disabled="!ctx.editable" @click="Object.assign(form, {action:'SHUTDOWN',deviceIds:[],reason:''}); open=true">新建申请</el-button></div>
      <el-table :data="state.approvals" empty-text="暂无申请">
        <el-table-column label="操作" min-width="120"><template #default="{row}">{{ actions[row.action] }}</template></el-table-column>
        <el-table-column prop="reason" label="原因" min-width="165"/>
        <el-table-column prop="requestedBy" label="申请人" min-width="100"/>
        <el-table-column label="设备范围" min-width="115"><template #default="{row}">{{ row.deviceIds.length }} 台 <el-tag v-if="row.thresholdReached" size="small" type="warning">达阈值</el-tag></template></el-table-column>
        <el-table-column label="状态" width="100"><template #default="{row}">{{ Date.now() >= row.expiresAt && row.state === 'PENDING' ? '已过期' : states[row.state] }}</template></el-table-column>
        <el-table-column label="操作" width="80"><template #default="{row}"><el-button link type="primary" @click="show(row)">详情</el-button></template></el-table-column>
      </el-table>
    </section>
    <el-dialog v-model="open" title="批量操作申请" width="640px" class="fx-dialog">
      <el-form label-position="top">
        <el-form-item label="操作"><el-select v-model="form.action"><el-option v-for="(title,key) in actions" :key="key" :value="key" :label="title"/></el-select></el-form-item>
        <el-form-item label="目标设备"><SmartTargets v-model="form.deviceIds"/></el-form-item>
        <el-form-item label="申请原因"><el-input v-model="form.reason" type="textarea" maxlength="500"/></el-form-item>
      </el-form>
      <h3 class="smart-subtitle">影响预览 · {{ targetRows.length }} 台</h3>
      <el-table :data="targetRows" max-height="210" empty-text="先选择设备"><el-table-column prop="name" label="设备"/><el-table-column prop="sn" label="SN"/><el-table-column label="状态"><template #default="{row}">{{ row.online ? '在线' : '离线' }}</template></el-table-column></el-table>
      <template #footer><el-button @click="open=false">取消</el-button><el-button type="primary" @click="request">提交演示审批</el-button></template>
    </el-dialog>
    <el-drawer :model-value="!!selected" @close="selected=null" title="审批详情" size="min(620px,100vw)" class="smart-drawer">
      <template v-if="selected">
        <h3>{{ actions[selected.action] }} · {{ states[selected.state] }}</h3>
        <p>{{ selected.reason }}</p>
        <p class="fx-muted">{{ selected.requestedBy }} · {{ selected.deviceIds.length }} 台 · {{ formatTimestamp(selected.expiresAt) }} 到期</p>
        <ul><li v-for="id in selected.deviceIds" :key="id">{{ ctx.devices.find(d => d.id === id)?.name || id }}</li></ul>
        <template v-if="selected.state === 'PENDING'">
          <el-form label-position="top"><el-form-item label="演示复核意见"><el-input v-model="note" type="textarea" maxlength="500"/></el-form-item></el-form>
          <div class="smart-actions"><el-button :disabled="!ctx.editable" @click="decide('REJECTED')">拒绝</el-button><el-button type="primary" :disabled="!ctx.editable" @click="decide('APPROVED')">模拟复核批准</el-button></div>
        </template>
        <el-button v-if="selected.state === 'APPROVED'" :disabled="!ctx.editable" @click="preview">预览执行</el-button>
        <el-table v-if="results.length" :data="results"><el-table-column prop="name" label="设备"/><el-table-column prop="result" label="预览结果" min-width="200"/></el-table>
        <h3 class="smart-subtitle">处理记录</h3>
        <el-timeline><el-timeline-item :timestamp="formatTimestamp(selected.requestedAt)">{{ selected.requestedBy }} 提交申请</el-timeline-item><el-timeline-item v-for="(item,i) in selected.history" :key="i" :timestamp="formatTimestamp(item.at)">{{ item.actor }} {{ states[item.decision] }} · {{ item.note }}</el-timeline-item></el-timeline>
      </template>
    </el-drawer>
  </div>
</template>
