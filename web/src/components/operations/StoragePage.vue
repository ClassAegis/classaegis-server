<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { useOperations, bytesLabel, stateLabel } from './useOperations.js'
import { formatTimestamp } from '../../utils/datetime.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, userKey: String })
const status = ref(null), backups = ref([]), page = ref(1), policyOpen = ref(false), verification = ref(null), form = reactive({})
const storageKey = `classaegis_backup_pending:${props.userKey}`
const pending = ref(sessionStorage.getItem(storageKey) || '')
const { request, refresh, mutate, loading, busy, error, writable } = useOperations(props, async () => { const [s,b] = await Promise.all([request('/storage'), request(`/storage/backups?offset=${(page.value - 1) * 20}&limit=20`)]); status.value = s; backups.value = b })
defineExpose({ refresh })
const usedPercent = computed(() => status.value?.totalBytes ? Math.round(100 * (1 - status.value.freeBytes / status.value.totalBytes)) : 0)
const queued = computed(() => status.value?.backups.filter(row => ['QUEUED','RUNNING'].includes(row.state)).reduce((n,row) => n + row.count, 0) || 0)
async function backup() {
  try { await ElMessageBox.confirm('创建校内数据库加密快照？备份不含密钥文件、媒体和安装包，任务会在后台执行。', '立即备份') } catch { return }
  if (!pending.value) { pending.value = crypto.randomUUID(); sessionStorage.setItem(storageKey, pending.value) }
  if (await mutate(() => request('/storage/backups', 'POST', { requestId: pending.value }), '备份已进入持久化队列')) { pending.value = ''; sessionStorage.removeItem(storageKey) }
}
function editPolicy() { const p = status.value.policy; Object.assign(form, { revision: p.revision, enabled: p.backupEnabled, retentionDays: p.retentionDays, intervalHours: p.intervalHours }); policyOpen.value = true }
async function savePolicy() { if (await mutate(() => request('/storage/policy', 'PUT', form))) policyOpen.value = false }
async function verify(row) { verification.value = null; await mutate(async () => { verification.value = await request(`/storage/backups/${row.id}/verify`, 'POST') }, '备份完整性与版本校验通过') }
</script>

<template>
  <div class="ops-page"><header class="page-heading"><div><h1>校内存储与备份</h1><p>查看本机容量、备份队列和可恢复性校验结果。</p></div><div class="ops-inline"><el-button :loading="loading" @click="refresh"><el-icon><Refresh /></el-icon>刷新</el-button><el-button :disabled="!writable || !status" @click="editPolicy">备份策略</el-button><el-button type="primary" :disabled="!writable || !status?.keyConfigured || queued > 0" :loading="busy" @click="backup">{{ pending ? '重试本次备份请求' : '立即备份' }}</el-button></div></header>
    <el-alert v-if="demoMode" title="结构预览 · 本页需管理员登录校内服务。" type="info" :closable="false" /><el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-alert v-if="status && !status.keyConfigured" title="尚未配置独立备份密钥。请在部署环境设置 SP_BACKUP_KEY_FILE，核心校内服务仍可使用。" type="warning" :closable="false" />
    <div class="ops-summary"><div><span>备份所在磁盘可用空间</span><strong>{{ bytesLabel(status?.freeBytes) }}</strong><el-progress v-if="status?.available" :percentage="usedPercent" :stroke-width="5" :show-text="false" /></div><div><span>备份队列</span><strong>{{ queued }} 项</strong><small class="ops-secondary">单任务串行执行</small></div><div><span>云端待发送</span><strong>{{ status?.cloudQueue?.pending ?? '—' }} 项</strong><small class="ops-secondary">最早 {{ formatTimestamp(status?.cloudQueue?.oldestAt, '无积压') }}</small></div></div>
    <section class="ops-panel"><div class="ops-toolbar"><div><h2>备份记录</h2><p>{{ status?.policy?.backupEnabled ? `自动备份每${status.policy.intervalHours}小时一次，保留${status.policy.retentionDays}天` : '自动备份未启用' }} · 至少保留一份已校验的新备份</p></div></div><el-table v-loading="loading" :data="backups" empty-text="暂无备份记录"><el-table-column label="创建时间" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.createdAt) }}<small class="ops-secondary">{{ row.createdBy }}</small></template></el-table-column><el-table-column label="状态" min-width="140"><template #default="{ row }"><el-tag :type="row.state === 'COMPLETED' && !row.errorCode ? 'success' : row.state === 'FAILED' || row.errorCode ? 'danger' : 'info'" size="small">{{ stateLabel(row.state) }}</el-tag><small v-if="row.errorCode" class="ops-secondary">{{ row.errorCode }}</small></template></el-table-column><el-table-column label="大小 / 行数" min-width="150"><template #default="{ row }">{{ bytesLabel(row.sizeBytes) }}<small class="ops-secondary">{{ row.rowCount ?? '—' }} 行</small></template></el-table-column><el-table-column label="最近校验" min-width="175"><template #default="{ row }">{{ formatTimestamp(row.verifiedAt, '尚未校验') }}</template></el-table-column><el-table-column label="校验摘要" min-width="155"><template #default="{ row }"><span :title="row.sha256">{{ row.sha256 ? row.sha256.slice(0,16) + '…' : '—' }}</span></template></el-table-column><el-table-column label="操作" width="120"><template #default="{ row }"><el-button link type="primary" :disabled="!writable || busy || row.state !== 'COMPLETED'" @click="verify(row)">恢复前校验</el-button></template></el-table-column></el-table><div class="ops-tab-actions"><el-button :disabled="page === 1 || loading" @click="page--; refresh()">上一页</el-button><el-button :disabled="backups.length < 20 || loading" @click="page++; refresh()">下一页</el-button></div></section>
    <el-alert v-if="verification" :title="`校验通过：${verification.tables}张表、${verification.rows}行。可使用同版本离线工具恢复至已迁移的空数据库。`" type="success" :closable="false" />
    <section class="ops-panel"><h2>备份范围与恢复</h2><p class="ops-help">数据库采用一致性快照、分块加密并自动校验；校内密钥文件单独保管。媒体文件与安装包需要另行备份。备份归档保存在部署配置指定的本机目录，下载不对普通管理接口开放。</p><p class="ops-help">恢复工具仅接受已迁移且业务表为空的目标库，不覆盖在线数据库。操作前停止原SP，按部署文档运行 --prepare-restore-db 和 --restore-backup；恢复后需单独恢复原主密钥、JWT密钥与Broker密钥。</p></section>
    <el-dialog v-model="policyOpen" title="备份策略" width="500px" :close-on-click-modal="false"><el-form label-position="top"><el-form-item label="启用自动备份"><el-switch v-model="form.enabled" :disabled="!status?.keyConfigured" /></el-form-item><el-form-item label="间隔（小时）"><el-input-number v-model="form.intervalHours" :min="1" :max="168" /></el-form-item><el-form-item label="归档保留天数"><el-input-number v-model="form.retentionDays" :min="1" :max="3650" /></el-form-item></el-form><p class="ops-help">仅清理本模块生成的过期归档；保留备份元数据，保留至少一份已校验的新备份，不删除业务与审计记录。</p><el-alert v-if="error" :title="error" type="error" :closable="false" /><template #footer><el-button @click="policyOpen = false">取消</el-button><el-button type="primary" :loading="busy" @click="savePolicy">保存策略</el-button></template></el-dialog>
  </div>
</template>
