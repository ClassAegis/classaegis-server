<script setup>
import { provide, reactive, ref, watch } from 'vue'
import { Tickets } from '@element-plus/icons-vue'
import WorkOrdersPage from './WorkOrdersPage.vue'

const storageKey = 'classaegis_teacher_repair'
const hasDeviceLink = new URLSearchParams(location.search).has('repairDevice')
const token = ref(sessionStorage.getItem(storageKey) || '')
const form = reactive({ username: '', password: '' })
const workOrders = reactive({ focusTicket: '' })
const busy = ref(false)
const error = ref('')
const tab = ref(hasDeviceLink ? 'repair' : 'automation')
const runs = ref([])
const automationError = ref('')
const pendingRun = ref('')

function logout() {
  sessionStorage.removeItem(storageKey)
  token.value = ''
  runs.value = []
}

async function api(path, options = {}) {
  const headers = options.body ? { 'Content-Type': 'application/json' } : {}
  if (token.value) headers.Authorization = 'Bearer ' + token.value
  const response = await fetch(path, { ...options, headers })
  const body = await response.json()
  if (!response.ok) {
    if (token.value && (response.status === 401 || response.status === 403 && path.startsWith('/api/v1/ops/work-orders?'))) logout()
    const reason = new Error(body.message || '请求失败')
    reason.status = response.status
    throw reason
  }
  return body
}

async function login() {
  if (busy.value || !form.username || !form.password) return
  busy.value = true
  error.value = ''
  try {
    const result = await api('/api/v1/auth/login', { method: 'POST', body: JSON.stringify(form) })
    if (result.role !== 'TEACHER') throw new Error('请使用教师报修账号')
    sessionStorage.setItem(storageKey, result.accessToken)
    token.value = result.accessToken
  } catch (reason) { error.value = reason.message }
  finally { form.password = ''; busy.value = false }
}

provide('smart-console', {
  state: workOrders, devices: [], teacher: true, demoMode: false, editable: true, api,
})

async function loadAutomation() {
  const credential = token.value
  automationError.value = ''
  try {
    const result = await api('/api/v1/ops/automation/teacher/runs')
    if (token.value === credential) runs.value = result
  } catch (reason) { if (token.value === credential) automationError.value = reason.message }
}
async function cancelRun(id) {
  if (pendingRun.value) return
  pendingRun.value = id
  try {
    await api('/api/v1/ops/automation/teacher/runs/' + id + '/cancel', { method: 'POST' })
    await loadAutomation()
  } catch (reason) { automationError.value = reason.message }
  finally { pendingRun.value = '' }
}
watch([token, tab], () => { if (token.value && tab.value === 'automation') loadAutomation() }, { immediate: true })
</script>

<template>
  <main class="teacher-repair">
    <header class="teacher-repair-header">
      <h1><el-icon><Tickets /></el-icon>课佑 · 教师工作台</h1>
      <el-button v-if="token" text @click="logout">退出登录</el-button>
    </header>
    <template v-if="token">
      <el-tabs v-model="tab">
        <el-tab-pane label="教室自动锁屏" name="automation">
          <el-button @click="loadAutomation">刷新</el-button>
          <el-alert v-if="automationError" :title="automationError" type="error" :closable="false" />
          <el-table :data="runs" empty-text="授权教室暂无待取消的锁屏">
            <el-table-column label="教室" prop="room_name" />
            <el-table-column label="设备" prop="device_name" />
            <el-table-column label="预计下发"><template #default="{ row }">{{ row.due_at ? new Date(row.due_at).toLocaleTimeString() : '等待提醒回执' }}</template></el-table-column>
            <el-table-column label="操作"><template #default="{ row }"><el-button link type="danger" :loading="pendingRun === row.id" @click="cancelRun(row.id)">取消本次锁屏</el-button></template></el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="报修工单" name="repair" lazy>
          <el-alert v-if="!hasDeviceLink" title="提交新报修需要扫描设备二维码" type="info" :closable="false" class="teacher-repair-notice" />
          <WorkOrdersPage />
        </el-tab-pane>
      </el-tabs>
    </template>
    <form v-else class="teacher-repair-login" @submit.prevent="login">
      <h2>教师账号登录</h2>
      <label>账号<el-input v-model="form.username" autocomplete="username" maxlength="64" required /></label>
      <label>密码<el-input v-model="form.password" autocomplete="current-password" maxlength="72" type="password" show-password required /></label>
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
      <el-button type="primary" native-type="submit" :loading="busy">登录</el-button>
    </form>
  </main>
</template>

<style scoped>
.teacher-repair { max-width: 1120px; padding: 20px; margin: auto; }
.teacher-repair-header { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; padding-bottom: 20px; }
.teacher-repair-header h1 { display: flex; align-items: center; gap: 8px; font-size: 20px; margin: 0; }
.teacher-repair-login { display: grid; gap: 16px; width: min(100%, 360px); margin: 28px auto; }
.teacher-repair-login h2 { margin: 0; font-size: 18px; }
.teacher-repair-login label { display: grid; gap: 6px; font-size: 14px; }
.teacher-repair-notice { margin-bottom: 16px; }
</style>
