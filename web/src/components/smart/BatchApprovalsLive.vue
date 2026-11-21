<script setup>
import { inject, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import DevicePicker from '../campus/DevicePicker.vue'
import { useCampusLoader } from '../campus/useCampus.js'
import { normalize } from '../../utils/campus.js'
import { formatTimestamp } from '../../utils/datetime.js'
import { uid } from '../../utils/smart-workspace.js'

const ctx = inject('smart-console')
const api = (path, options) => ctx.api(path, options)
const root = '/api/v1/ops/batch-approvals'
const rows = ref([])
const threshold = ref(null)
const page = ref(0)
const selected = ref(null)
const open = ref(false)
const devices = ref([])
const note = ref('')
const busy = ref(false)
const form = reactive({ action: 'REBOOT', reason: '', expiresHours: 4, appId: '', policyId: '' })
const actions = { REBOOT: '重启', SHUTDOWN: '关机', SOFTWARE_UNINSTALL: '软件卸载', FEATURE_POLICY_APPLY: '策略发布' }
const policies = ref([])
async function searchPolicies() {
  try { policies.value = normalize(await api('/api/v1/ops/extensions/policies?limit=100')).items }
  catch (reason) { ElMessage.error(reason.message) }
}
const states = { PENDING: '待审批', APPROVED: '已批准', REJECTED: '已拒绝', EXPIRED: '已过期' }
const tones = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger', EXPIRED: 'info' }
let pending = null
const { refresh, loading, error } = useCampusLoader(async () => {
  const result = normalize(await api(root + '?offset=' + page.value * 20 + '&limit=20'))
  rows.value = result.items
  threshold.value = result.threshold
})

function begin() {
  pending = null
  devices.value = []
  Object.assign(form, { action: 'REBOOT', appId: '', policyId: '' })
  form.reason = ''
  form.expiresHours = 4
  open.value = true
}

async function submit() {
  const policy = policies.value.find(item => item.id === form.policyId)
  if (form.action === 'FEATURE_POLICY_APPLY' && !policy) return ElMessage.warning('请选择策略')
  if (form.action === 'SOFTWARE_UNINSTALL' && !form.appId.trim()) return ElMessage.warning('请填写软件标识')
  const parameters = form.action === 'FEATURE_POLICY_APPLY' ? { policyId: policy.id, revision: policy.revision }
    : form.action === 'SOFTWARE_UNINSTALL' ? { appId: form.appId.trim() } : {}
  const body = { action: form.action, expiresHours: form.expiresHours, reason: form.reason.trim(), parameters, deviceIds: devices.value.map(device => device.id) }
  const content = JSON.stringify(body)
  if (pending?.content !== content) pending = { content, id: uid() }
  busy.value = true
  try {
    selected.value = normalize(await api(root, { method: 'POST', body: JSON.stringify({ ...body, requestId: pending.id }) }))
    note.value = ''
    open.value = false
    page.value = 0
    await refresh()
  } catch (reason) { ElMessage.error(reason.message) }
  finally { busy.value = false }
}

async function review(state) {
  if (state === 'APPROVED') {
    try { await ElMessageBox.confirm(`批准后为 ${selected.value.devices.length} 台设备创建${actions[selected.value.action]}任务。`, '批准操作', { type: 'warning' }) }
    catch { return }
  }
  busy.value = true
  try {
    selected.value = normalize(await api(root + '/' + selected.value.id + '/review', {
      method: 'POST', body: JSON.stringify({ state, note: note.value.trim() }),
    }))
    await refresh()
  } catch (reason) { ElMessage.error(reason.message) }
  finally { busy.value = false }
}
</script>

<template>
  <div class="smart-stack">
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section class="fx-panel">
      <div class="fx-section-title">
        <div><h3>操作审批</h3><p v-if="threshold">关机须审批。重启、卸载和策略发布达到 {{ threshold }} 台须审批。</p></div>
        <div class="smart-actions">
          <el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button>
          <el-button v-if="ctx.editable" type="primary" :icon="Plus" @click="begin">新建申请</el-button>
        </div>
      </div>
      <el-table v-loading="loading" :data="rows" empty-text="暂无审批申请">
        <el-table-column label="操作" width="115"><template #default="{row}">{{ actions[row.action] }}</template></el-table-column>
        <el-table-column prop="reason" label="申请原因" min-width="210" />
        <el-table-column prop="requester" label="申请人" width="120" />
        <el-table-column label="影响范围" width="105"><template #default="{row}">{{ row.devices.length }} 台</template></el-table-column>
        <el-table-column label="状态" width="100"><template #default="{row}"><el-tag :type="tones[row.state]">{{ states[row.state] }}</el-tag></template></el-table-column>
        <el-table-column label="截止时间" min-width="160"><template #default="{row}">{{ formatTimestamp(row.expiresAt) }}</template></el-table-column>
        <el-table-column label="详情" width="85"><template #default="{row}"><el-button link type="primary" @click="selected=row; note=''">查看</el-button></template></el-table-column>
      </el-table>
      <div class="smart-actions">
        <el-button :disabled="page===0 || loading" @click="page--; refresh()">上一页</el-button>
        <el-button :disabled="rows.length<20 || loading" @click="page++; refresh()">下一页</el-button>
      </div>
    </section>
    <el-dialog v-model="open" title="新建操作申请" width="min(680px, 94vw)" :close-on-click-modal="false">
      <el-form label-position="top" :disabled="busy">
        <el-form-item label="操作"><el-select v-model="form.action"><el-option v-for="(label,key) in actions" :key="key" :label="label" :value="key" /></el-select></el-form-item>
        <el-form-item v-if="form.action === 'FEATURE_POLICY_APPLY'" label="策略">
          <el-select v-model="form.policyId" filterable @visible-change="visible => visible && searchPolicies()"><el-option v-for="policy in policies" :key="policy.id" :value="policy.id" :label="policy.name + ' · 版本 ' + policy.revision" /></el-select>
        </el-form-item>
        <el-form-item v-else label="目标设备"><DevicePicker v-model="devices" :api="api" hint="" /></el-form-item>
        <el-form-item v-if="form.action === 'SOFTWARE_UNINSTALL'" label="软件标识"><el-input v-model="form.appId" maxlength="128" /></el-form-item>
        <el-form-item label="原因"><el-input v-model="form.reason" type="textarea" maxlength="500" /></el-form-item>
        <el-form-item label="审批时限（小时）"><el-input-number v-model="form.expiresHours" :min="1" :max="24" /></el-form-item>
      </el-form>
      <template #footer><el-button :disabled="busy" @click="open=false">取消</el-button><el-button type="primary" :loading="busy" :disabled="(form.action === 'FEATURE_POLICY_APPLY' ? !form.policyId : !devices.length) || !form.reason.trim()" @click="submit">提交申请</el-button></template>
    </el-dialog>
    <el-drawer :model-value="!!selected" @close="selected=null" title="操作申请详情" size="min(640px, 100vw)">
      <template v-if="selected">
        <el-tag :type="tones[selected.state]">{{ states[selected.state] }}</el-tag>
        <h3>{{ actions[selected.action] }}</h3>
        <p v-if="selected.parameters.appId">软件标识 {{ selected.parameters.appId }}</p>
        <p v-if="selected.parameters.policyId">策略 {{ selected.parameters.policyId }} · 版本 {{ selected.parameters.revision }}</p>
        <p>{{ selected.reason }}</p>
        <el-table :data="selected.devices" max-height="300"><el-table-column prop="name" label="设备" /><el-table-column prop="sn" label="设备序列号" /></el-table>
        <template v-if="selected.canReview">
          <el-form label-position="top"><el-form-item label="审核意见"><el-input v-model="note" type="textarea" maxlength="500" /></el-form-item></el-form>
          <div class="smart-actions"><el-button :disabled="!note.trim() || busy" @click="review('REJECTED')">拒绝</el-button><el-button type="primary" :loading="busy" :disabled="!note.trim()" @click="review('APPROVED')">批准并下发</el-button></div>
        </template>
        <template v-if="selected.reviewer"><p>{{ selected.reviewer }} · {{ formatTimestamp(selected.reviewedAt) }}</p><p>{{ selected.reviewNote }}</p></template>
        <p v-if="selected.taskId">指令任务 {{ selected.taskId }}</p>
      </template>
    </el-drawer>
  </div>
</template>
