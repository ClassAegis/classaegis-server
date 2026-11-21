<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, Plus, Refresh, Search } from '@element-plus/icons-vue'
import DevicePicker from './DevicePicker.vue'
import CampusPager from './CampusPager.vue'
import { campusGet, useCampusLoader } from './useCampus.js'
import { errorMessage, label, normalize, tone } from '../../utils/campus.js'
import { formatTimestamp } from '../../utils/datetime.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean })
const tab = ref('reports'), reports = ref([]), requests = ref([]), reportOffset = ref(0), requestOffset = ref(0)
const filterDevice = ref([]), filterOpen = ref(false), activeFilter = ref(null)
const requestOpen = ref(false), selected = ref([]), busy = ref(false), actionError = ref(''), requestResult = ref(null)
const reportOpen = ref(false), report = ref(null), reportLoading = ref(false), reportError = ref(''), search = ref('')
const writable = computed(() => props.canWrite && !props.demoMode)
const filteredReport = computed(() => {
  const content = report.value?.report || ''
  if (!search.value.trim()) return content
  return content.split('\n').filter(line => line.toLowerCase().includes(search.value.trim().toLowerCase())).join('\n') || '没有匹配的行'
})
const { loading, error, refresh } = useCampusLoader(async () => {
  const filter = activeFilter.value ? `&deviceId=${encodeURIComponent(activeFilter.value.id)}` : ''
  const [received, sent] = await Promise.all([campusGet(props, `/diagnostics/reports?offset=${reportOffset.value}&limit=20${filter}`), campusGet(props, `/diagnostics/requests?offset=${requestOffset.value}&limit=20${filter}`)])
  reports.value = received || []; requests.value = sent || []
})
defineExpose({ refresh })
function page(value) { if (tab.value === 'reports') reportOffset.value = value; else requestOffset.value = value; refresh() }
function openRequest() { selected.value = []; actionError.value = ''; requestResult.value = null; requestOpen.value = true }
async function request() {
  if (!writable.value || busy.value) return
  if (selected.value.length !== 1) { actionError.value = '请选择一台要采集诊断的设备'; return }
  busy.value = true; actionError.value = ''
  try {
    requestResult.value = normalize(await props.api(`/api/v1/diagnostics/devices/${selected.value[0].id}/requests`, { method: 'POST' }))
    tab.value = 'requests'; requestOffset.value = 0
    ElMessage.success('诊断请求已入队，报告将在设备采集并上传后出现'); await refresh()
  } catch (reason) { actionError.value = reason.status ? errorMessage(reason) : '请求结果尚未确认。请关闭窗口并刷新采集记录，确认是否已创建，再决定是否重新请求。' }
  finally { busy.value = false }
}
async function openReport(id) {
  report.value = null; search.value = ''; reportError.value = ''; reportOpen.value = true; reportLoading.value = true
  try { report.value = await campusGet(props, `/diagnostics/reports/${id}`) }
  catch (reason) { reportError.value = `${reason.message}；报告可能已按保留策略清理。` }
  finally { reportLoading.value = false }
}
function download() {
  if (!report.value) return
  const blob = new Blob([report.value.report], { type: 'text/plain;charset=utf-8' }), url = URL.createObjectURL(blob), anchor = document.createElement('a')
  anchor.href = url; anchor.download = `classaegis-diagnostic-${report.value.id}.txt`; anchor.click(); setTimeout(() => URL.revokeObjectURL(url), 1000)
}
function applyFilter() { activeFilter.value = filterDevice.value[0] || null; reportOffset.value = 0; requestOffset.value = 0; filterOpen.value = false; refresh() }
function requestLabel(row) { return row.reportId ? '报告已收到' : row.commandStatus === 'SUCCESS' ? '执行完成 · 暂无报告' : label(row.commandStatus) }
</script>

<template>
  <div class="campus-page">
    <div class="page-heading"><div><h1>诊断中心</h1><p>收集设备运行线索，让排查问题有据可查。</p></div><div class="campus-actions"><el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button><el-button type="primary" :icon="Plus" :disabled="!canWrite" @click="openRequest">采集诊断</el-button></div></div>
    <el-alert v-if="demoMode" title="只读演示 · 报告与采集记录均为示例，没有读取真实设备。" type="info" :closable="false" />
    <el-alert v-else-if="!canWrite" title="当前为只读审计账号，可以查看与下载已有诊断报告。" type="info" :closable="false" />
    <el-alert v-if="error" :title="`加载失败：${error}`" type="error" :closable="false" />
    <div class="campus-diagnostic-intro"><div><h3>校内诊断，按需采集</h3><p>版本与连接状态、配置同步、回执积压、运行指标及日志尾部。敏感凭据自动脱敏，报告保留在本校服务端。</p></div><div class="campus-retention"><span>默认保留 <strong>14 天</strong></span><span>单份上限 <strong>256 KiB</strong></span></div></div>
    <div class="panel campus-panel"><el-tabs v-model="tab"><el-tab-pane :label="`诊断报告 · ${reports.length}`" name="reports" /><el-tab-pane :label="`采集记录 · ${requests.length}`" name="requests" /></el-tabs><div class="campus-toolbar"><div class="campus-actions"><el-button :icon="Search" :disabled="loading" @click="filterDevice = activeFilter ? [activeFilter] : []; filterOpen = true">按设备筛选</el-button><el-tag v-if="activeFilter" closable @close="filterDevice = []; applyFilter()">{{ activeFilter.name || activeFilter.sn }}</el-tag><span v-else class="campus-muted">全部设备</span></div><span class="campus-muted">每 30 秒更新</span></div>
      <el-table v-if="tab === 'reports'" v-loading="loading" :data="reports" empty-text="暂无诊断报告，可发起一次设备采集"><el-table-column label="报告摘要" min-width="240"><template #default="{ row }"><button class="campus-row-link" @click="openReport(row.id)">{{ row.summary || '设备诊断报告' }}</button><small class="campus-subline">{{ row.id }}</small></template></el-table-column><el-table-column label="设备" min-width="180"><template #default="{ row }"><div class="campus-cell"><strong>{{ row.name || row.sn || row.deviceId }}</strong><small>{{ row.sn }}</small></div></template></el-table-column><el-table-column label="大小" width="100"><template #default="{ row }">{{ (row.sizeBytes / 1024).toFixed(1) }} KiB</template></el-table-column><el-table-column label="收到时间" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.createdAt) }}</template></el-table-column><el-table-column label="操作" width="95" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="openReport(row.id)">查看报告</el-button></template></el-table-column></el-table>
      <el-table v-else v-loading="loading" :data="requests" empty-text="暂无采集记录"><el-table-column label="设备" min-width="180"><template #default="{ row }"><div class="campus-cell"><strong>{{ row.name || row.sn || row.deviceId }}</strong><small>{{ row.sn }}</small></div></template></el-table-column><el-table-column label="采集进度" min-width="170"><template #default="{ row }"><el-tag :type="row.reportId ? 'success' : tone(row.commandStatus)">{{ requestLabel(row) }}</el-tag></template></el-table-column><el-table-column label="发起时间" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.createdAt) }}</template></el-table-column><el-table-column label="指令有效期至" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.expiresAt) }}</template></el-table-column><el-table-column label="错误" min-width="150"><template #default="{ row }">{{ row.error || '—' }}</template></el-table-column><el-table-column label="报告" width="95" fixed="right"><template #default="{ row }"><el-button v-if="row.reportId" link type="primary" @click="openReport(row.reportId)">查看报告</el-button><span v-else class="campus-muted">尚未收到</span></template></el-table-column></el-table>
      <CampusPager :offset="tab === 'reports' ? reportOffset : requestOffset" :count="tab === 'reports' ? reports.length : requests.length" :loading="loading" @change="page" />
    </div><p class="campus-hint">采集指令有效期为 10 分钟；已采集报告可在断网恢复后补传。报告受存储预算及保留策略约束，采集成功不等于报告永久保留。</p>

    <el-dialog v-model="requestOpen" title="采集设备诊断" width="620px" class="campus-dialog" :close-on-click-modal="false" :show-close="!busy" :close-on-press-escape="!busy"><template v-if="!requestResult"><el-alert v-if="actionError" :title="actionError" type="error" :closable="false" /><DevicePicker v-model="selected" :api="api" :demo-mode="demoMode" capability="DIAGNOSTICS_COLLECT" :max="1" :disabled="busy" /><div class="campus-note">将收集什么<p>Core / Ability 运行状态、磁盘剩余空间、配置版本、待传回执和日志尾部。不会扫描用户文件或上传配置文件。</p><p>每设备每分钟最多一次；离线设备可等待上线执行。</p></div></template><template v-else><el-result icon="success" title="采集请求已入队" sub-title="请在采集记录查看进度，报告收到后即可查看。" /><div class="campus-note">请求编号<p>{{ requestResult.requestId }}</p>指令有效期至 {{ formatTimestamp(requestResult.expiresAt) }}</div></template><template #footer><el-button :disabled="busy" @click="requestOpen = false">{{ requestResult ? '完成' : '关闭' }}</el-button><el-button v-if="!requestResult" type="primary" :loading="busy" :disabled="!writable" @click="request">{{ demoMode ? '演示模式不可采集' : '确认采集' }}</el-button></template></el-dialog>
    <el-dialog v-model="filterOpen" title="筛选诊断设备" width="620px" class="campus-dialog"><DevicePicker v-model="filterDevice" :api="api" :demo-mode="demoMode" :max="1" /><template #footer><el-button @click="filterOpen = false">取消</el-button><el-button type="primary" @click="applyFilter">应用筛选</el-button></template></el-dialog>
    <el-drawer v-model="reportOpen" title="诊断报告" size="min(900px, 100vw)" class="campus-drawer"><div v-loading="reportLoading"><el-alert v-if="reportError" :title="reportError" type="error" :closable="false" /><template v-if="report"><div class="campus-detail-heading"><h2>{{ report.summary }}</h2><p>{{ formatTimestamp(report.createdAt) }} · {{ (report.sizeBytes / 1024).toFixed(1) }} KiB</p><small class="campus-muted">{{ report.id }}</small></div><div class="campus-toolbar"><el-input v-model="search" clearable placeholder="筛选报告中的文本行" aria-label="搜索诊断报告" /><el-button :icon="Download" @click="download">下载文本</el-button></div><pre class="campus-report">{{ filteredReport }}</pre><p class="campus-hint">展示服务端返回的脱敏文本；下载包含完整报告，不受当前搜索影响。</p></template></div></el-drawer>
  </div>
</template>
