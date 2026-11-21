<script setup>
import { inject, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, VideoPlay } from '@element-plus/icons-vue'
import DevicePicker from '../campus/DevicePicker.vue'
import { useCampusLoader } from '../campus/useCampus.js'
import { normalize } from '../../utils/campus.js'
import { formatTimestamp } from '../../utils/datetime.js'
import { uid } from '../../utils/smart-workspace.js'

const ctx = inject('smart-console')
const root = '/api/v1/ops/preflight'
const api = (path, options) => ctx.api(path, options)
const selected = ref([])
const settings = reactive({ network: true, audio: true, disk: true, client: true, diskMin: 5, latencyMax: 10000 })
const runs = ref([])
const current = ref(new URLSearchParams(location.search).get('preflightRun') || '')
const detail = ref(null)
const busy = ref(false)
const labels = { PENDING: '等待回执', PASS: '通过', ATTENTION: '待处理', OFFLINE: '设备离线', SKIPPED: '校历跳过' }
const tones = { PASS: 'success', ATTENTION: 'warning', OFFLINE: 'warning', PENDING: 'primary', SKIPPED: 'info' }
let pending = null
const reports = new Map()

const { refresh, loading, error } = useCampusLoader(async () => {
  runs.value = normalize(await api(root))
  if (!current.value) current.value = runs.value[0]?.id || ''
  if (current.value) {
    const id = current.value
    const result = await api(root + '/' + id)
    if (current.value === id) detail.value = result
  }
})

function choose(id) {
  current.value = id
  detail.value = null
  return refresh()
}

async function start() {
  const body = { ...settings, deviceIds: selected.value.map(row => row.id) }
  const content = JSON.stringify(body)
  if (pending?.content !== content) pending = { content, id: uid() }
  busy.value = true
  try {
    const run = await api(root, { method: 'POST', body: JSON.stringify({ ...body, requestId: pending.id }) })
    pending = null
    current.value = run.id
    detail.value = run
    await refresh()
  } catch (reason) { ElMessage.error(reason.message) }
  finally { busy.value = false }
}

async function repair(row) {
  const id = current.value
  const key = id + ':' + row.deviceId
  if (!reports.has(key)) reports.set(key, uid())
  busy.value = true
  try {
    const order = await api(root + '/' + id + '/work-order', { method: 'POST',
      body: JSON.stringify({ deviceId: row.deviceId, requestId: reports.get(key) }) })
    ctx.state.focusTicket = order.id
    ctx.navigate('work-orders')
  } catch (reason) { ElMessage.error(reason.message) }
  finally { busy.value = false }
}
</script>

<template>
  <div class="smart-stack">
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section class="fx-panel" v-if="ctx.editable">
      <div class="fx-section-title"><h3>发起课前自检</h3></div>
      <el-form label-position="top" :disabled="busy">
        <el-form-item label="检查设备"><DevicePicker v-model="selected" :api="api" hint="" /></el-form-item>
        <div class="smart-checklist">
          <el-checkbox v-model="settings.client">客户端心跳</el-checkbox>
          <el-checkbox v-model="settings.network">指令响应耗时</el-checkbox>
          <el-checkbox v-model="settings.audio">音频设备状态</el-checkbox>
          <el-checkbox v-model="settings.disk">磁盘剩余空间</el-checkbox>
        </div>
        <div class="fx-form-grid">
          <el-form-item v-if="settings.disk" label="每块磁盘最少可用空间（GiB）"><el-input-number v-model="settings.diskMin" :min="1" :max="1024" /></el-form-item>
          <el-form-item v-if="settings.network" label="最大指令响应时间（ms）"><el-input-number v-model="settings.latencyMax" :min="1" :max="120000" /></el-form-item>
        </div>
        <el-button type="primary" :icon="VideoPlay" :loading="busy" :disabled="!selected.length" @click="start">立即自检</el-button>
      </el-form>
    </section>
    <section class="fx-panel">
      <div class="fx-section-title">
        <h3>检查结果</h3>
        <div class="smart-actions">
          <el-select :model-value="current" placeholder="选择检查记录" style="width: 215px" :disabled="loading" @update:model-value="choose">
            <el-option v-for="run in runs" :key="run.id" :value="run.id" :label="formatTimestamp(run.createdAt) + ' · ' + run.deviceCount + ' 台'" />
          </el-select>
          <el-button :icon="Refresh" :loading="loading" @click="refresh">刷新回执</el-button>
        </div>
      </div>
      <el-table :data="detail?.results ?? []" empty-text="暂无检查结果">
        <el-table-column prop="name" label="设备" min-width="140" />
        <el-table-column label="结果" width="120"><template #default="{row}"><el-tag :type="tones[row.state]">{{ labels[row.state] }}</el-tag></template></el-table-column>
        <el-table-column label="异常说明" min-width="230"><template #default="{row}">{{ row.issues.join('；') || '—' }}</template></el-table-column>
        <el-table-column v-if="ctx.editable" label="操作" width="100"><template #default="{row}"><el-button v-if="['ATTENTION','OFFLINE'].includes(row.state)" link type="primary" :disabled="busy" @click="repair(row)">转报修</el-button></template></el-table-column>
      </el-table>
    </section>
  </div>
</template>
